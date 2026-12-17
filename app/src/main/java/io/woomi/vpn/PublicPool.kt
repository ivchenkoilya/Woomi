package io.woomi.vpn

import android.net.VpnService
import java.net.URL
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

object Relay {
    init { System.loadLibrary("relay") }
    external fun bind(service: VpnService?)
    external fun start(fd: Int, info: String): Int
    external fun stop()
    external fun bytes(incoming: Boolean): Long
}

class Node(val ip:String, val port:Int, val method:String, private val password:String) {
    fun args() = "$ip:$port|$method|$password"
    var ms = 0
}

private fun un64(s:String):String {
    val normalized = s.replace('-','+').replace('_','/')
    return String(Base64.getDecoder().decode(normalized), Charsets.UTF_8)
}

// Strict SIP002 subset. Names, links, plugins, shell directives and routes in feeds
// are never executed. Only public numeric IPv4 addresses reach the native client.
fun readNode(line:String):Node? = runCatching {
    require(line.startsWith("ss://") && line.length in 18..2500)
    val raw = line.substringBefore('#').removePrefix("ss://").removeSuffix("/")
    require('?' !in raw)
    val body = if ('@' in raw) raw else un64(raw)
    val user = body.substringBeforeLast('@')
    val auth = if (':' in user) user else un64(user)
    val method=auth.substringBefore(':')
    require(method in setOf("aes-128-gcm","aes-256-gcm","chacha20-ietf-poly1305"))
    val password=auth.substringAfter(':',"")
    require(password.length in 4..196 && password.all {it.code in 33..126})
    val addr=body.substringAfterLast('@')
    val host=addr.substringBefore(':')
    val nums=host.split('.').map { piece -> piece.toInt().also { n-> require(n in 0..255 && n.toString()==piece) } }
    require(nums.size==4)
    val (a,b,c)=nums
    require(a in 1..223 && a !in setOf(10,127) &&
        !(a==100 && b in 64..127) && !(a==169 && b==254) && !(a==172 && b in 16..31) &&
        !(a==192 && b in setOf(0,88,168)) && !(a==198 && (b in 18..19 || b==51 && c==100)) &&
        !(a==203 && b==0 && c==113) && host!="168.63.129.16")
    val port = addr.substringAfter(':').toInt()
    require(port in 1..65535)
    Node(host,port,method,password)
}.getOrNull()

fun decodeFeed(body:String):List<Node> {
    val data=if("ss://" in body) body else runCatching { un64(body.filterNot(Char::isWhitespace)) }.getOrNull() ?: return emptyList()
    return Regex("ss://[^\\s\\\"'<>]{12,2500}").findAll(data)
        .mapNotNull{readNode(it.value)}.distinctBy{it.ip}.take(800).toList()
}

val publicServers = MutableStateFlow<List<Node>>(emptyList())
val Profile.shared get() = id.startsWith("pool-")
fun Vault.slot() = str("selected","pool-auto").takeIf{it in setOf("pool-1","pool-2")}?.last()?.digitToInt() ?: 0
fun Vault.poolName(i:Int) = when(i) {
    1 -> t("Сервер 01","Server 01")
    2 -> t("Сервер 02","Server 02")
    else -> t("Автовыбор","Automatic")
}

private fun download(url:String):List<Node> {
    val c=URL(url).openConnection() as HttpsURLConnection
    try {
        c.instanceFollowRedirects=false
        c.connectTimeout=4300; c.readTimeout=4700
        c.useCaches=false
        require(c.responseCode==200)
        val out=java.io.ByteArrayOutputStream()
        c.inputStream.use { input ->
            val buf=ByteArray(8192)
            while(true) {
                val n=input.read(buf)
                if(n<0)break
                require(out.size()+n<=1_600_000)
                out.write(buf,0,n)
            }
        }
        return decodeFeed(out.toString("UTF-8"))
    } finally { c.disconnect() }
}

suspend fun findNodes():List<Node> = coroutineScope {
    val feeds=listOf(
        "https://old.shadowmere.akiel.dev/",
        "https://raw.githubusercontent.com/Surfboardv2ray/TGParse/main/splitted/ss",
        "https://raw.githubusercontent.com/SoliSpirit/v2ray-configs/main/Protocols/ss.txt"
    ).map { url -> async(Dispatchers.IO){ runCatching { download(url) }.getOrDefault(emptyList()) } }.awaitAll()
    if(BuildConfig.DEBUG) android.util.Log.i("OrbitTest","Candidate counts "+feeds.map{it.size})
    val recent=feeds[0]
    val github=feeds[1].intersectByIp(feeds[2]) + feeds[1] + feeds[2]
    val ordered=(recent.intersectByIp(github)+recent.take(6)+github.take(6)+recent+github).distinctBy{it.ip}
    val winners=mutableListOf<Node>()
    // Limit attempts. Each candidate must answer an HTTPS DNS request via Shadowsocks.
    for(batch in ordered.take(16).chunked(4)){
        ensureActive()
        val passed=batch.map { node -> async(Dispatchers.IO) {
            node.ms=Relay.start(-1,node.args())
            node
        }}.awaitAll().filter{it.ms>0}
        winners.addAll(passed)
        if(winners.size>=2)break
    }
    winners.sortedBy{it.ms}.take(2)
}
private fun List<Node>.intersectByIp(other:List<Node>):List<Node>{
    val ips=other.map{it.ip}.toSet()
    return filter{it.ip in ips}
}
