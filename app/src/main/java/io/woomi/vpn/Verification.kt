package io.woomi.vpn

import android.net.ConnectivityManager
import android.net.InetAddresses
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*

data class Proof(val ip: String, val ms: Int)

// Every request uses the VPN's resolver and socket factory. Never retry over the default route.
private fun fetch(n: Network, host: String, path: String, address: Boolean): String {
    val c = n.openConnection(URL("https://$host/$path"), Proxy.NO_PROXY) as HttpsURLConnection
    try {
        c.connectTimeout = 3800
        c.readTimeout = 3800
        c.instanceFollowRedirects = false
        c.useCaches = false
        c.setRequestProperty("Connection", "close")
        c.setRequestProperty("Cache-Control", "no-store")
        if (!address) {
            check(c.responseCode == 204)
            return ""
        }
        check(c.responseCode == 200)
        val body = c.inputStream.bufferedReader().use { r ->
            buildString {
                repeat(if(path.isEmpty())65 else 2048) {
                    val x = r.read()
                    if (x < 0) return@buildString
                    append(x.toChar())
                }
            }.trim()
        }
        val ip = if(path.isEmpty()) body else body.lineSequence().first{it.startsWith("ip=")}.substring(3).trim()
        val parsed = InetAddresses.parseNumericAddress(ip)
        check(parsed is java.net.Inet4Address && !parsed.isSiteLocalAddress && !parsed.isAnyLocalAddress &&
            !parsed.isLoopbackAddress && !parsed.isLinkLocalAddress && !parsed.isMulticastAddress)
        numericNode("$ip:443","ip","")
        return ip
    } finally { c.disconnect() }
}

internal fun ConnectivityManager.routeOk(n: Network, dns: Set<InetAddress>, targets: List<InetAddress> = emptyList()): Boolean {
    if (activeNetwork != n || getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true) return false
    val link = getLinkProperties(n) ?: return false
    if (link.interfaceName.isNullOrBlank() || link.dnsServers.isEmpty() || !dns.containsAll(link.dnsServers)) return false
    val probes = listOf("1.1.1.1","8.8.8.8","2606:4700:4700::1111").map { InetAddresses.parseNumericAddress(it) }
    return (link.dnsServers + targets + probes).all { target ->
        link.routes.any { (android.os.Build.VERSION.SDK_INT < 33 || it.type == android.net.RouteInfo.RTN_UNICAST) && it.matches(target) && it.getInterface() == link.interfaceName }
    }
}

// The two HTTPS checks are independent and run concurrently. Each has a fallback.
// An HTTP error, unexpected exit or missing route never counts as a successful probe.
internal suspend fun ConnectivityManager.verify(
    n: Network, dns:Set<InetAddress>, expected:String?=null, failed:(String)->Unit={}
):Proof? = coroutineScope {
    if(!routeOk(n,dns)){failed("route");return@coroutineScope null}
    val start=SystemClock.elapsedRealtime()
    val resolved=java.util.concurrent.atomic.AtomicBoolean()
    suspend fun probe(address:Boolean):String? {
        val sources=if(address) listOf("api.ipify.org" to "", "www.cloudflare.com" to "cdn-cgi/trace")
                    else listOf("connectivitycheck.gstatic.com" to "generate_204","cp.cloudflare.com" to "generate_204")
        for((host,path) in sources){
            currentCoroutineContext().ensureActive()
            try {
                val ips=n.getAllByName(host).toList()
                if(ips.isEmpty() || !routeOk(n,dns,ips))continue
                resolved.set(true)
                val result=fetch(n,host,path,address)
                if(!address || expected==null || result==expected)return result
            } catch(e:CancellationException){throw e}
              catch(_:Exception){ /* try the other origin over this same network */ }
        }
        return null
    }
    val internet=async(Dispatchers.IO){probe(false)}
    val exit=probe(true)
    val ms=(SystemClock.elapsedRealtime()-start).toInt()
    val stable=internet.await()!=null
    when {
        !routeOk(n,dns)->failed("route")
        !resolved.get()->failed("dns")
        exit==null->failed("exit")
        !stable->failed("timeout")
        else->return@coroutineScope Proof(exit,ms)
    }
    null
}
