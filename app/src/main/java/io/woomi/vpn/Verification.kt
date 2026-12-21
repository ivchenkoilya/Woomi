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
import kotlinx.coroutines.delay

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
        val ip = c.inputStream.bufferedReader().use { r ->
            buildString {
                repeat(65) {
                    val x = r.read()
                    if (x < 0) return@buildString
                    append(x.toChar())
                }
            }.trim()
        }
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

internal suspend fun ConnectivityManager.verify(n: Network, dns: Set<InetAddress>): Proof? {
    return try {
        val start = SystemClock.elapsedRealtime()
        check(routeOk(n,dns,n.getAllByName("api.ipify.org").toList()))
        val exit = fetch(n,"api.ipify.org","",true)
        val latency = (SystemClock.elapsedRealtime()-start).toInt()
        delay(850)
        val stable = listOf("connectivitycheck.gstatic.com","cp.cloudflare.com").any { host ->
            runCatching {
                check(routeOk(n,dns,n.getAllByName(host).toList()))
                fetch(n,host,"generate_204",false)
            }.isSuccess
        }
        if (stable && routeOk(n,dns)) Proof(exit,latency) else null
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
      catch (_: Exception) { null }
}
