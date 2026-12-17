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
    var kind=if(method=="vless") "VLESS" else "Shadowsocks"
    val protocol get() = kind
}

private fun un64(s:String):String {
    val normalized = s.replace('-','+').replace('_','/')
    return String(Base64.getDecoder().decode(normalized), Charsets.UTF_8)
}

private val domain = Regex("""(?i)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}""")
private val uuid = Regex("""(?i)[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}""")

// Decode data only. Route policies, scripts, plugins and remote DNS are never imported.
fun readNode(line:String):Node? = runCatching {
    require(line.length in 18..2500)
    val raw=line.substringBefore('#')
    if(raw.startsWith("vless://")){
        val authority=raw.removePrefix("vless://").substringBefore('?')
        val id=authority.substringBefore('@')
        require(uuid.matches(id))
        val options=mutableMapOf<String,String>()
        for(field in raw.substringAfter('?', "").split('&')){
            if(field.isEmpty()) continue
            val key=field.substringBefore('=')
            require(key !in options)
            options[key]=java.net.URLDecoder.decode(field.substringAfter('=',""),"UTF-8")
        }
        require(options["type"]=="ws" && options["security"]=="tls")
        require(options["flow"].isNullOrEmpty() && options["encryption"].orEmpty() in setOf("","none"))
        require(options["allowInsecure"].orEmpty() in setOf("","0","false"))
        val host=options["host"].orEmpty().ifEmpty{options["sni"].orEmpty()}
        val sni=options["sni"].orEmpty().ifEmpty{host}
        require(listOf(host,sni).all{it.length<=253 && domain.matches(it)})
        val path=options["path"].orEmpty().ifEmpty{"/"}
        require(path.startsWith('/') && !path.startsWith("//") && path.length<=768 &&
            path.all{it.code in 33..126 && it!='|' && it!='#' && it!='\\'})
        return@runCatching numericNode(authority.substringAfter('@'),"vless","$id|$sni|$host|$path")
    }
    require(raw.startsWith("ss://"))
    val value=raw.removePrefix("ss://").removeSuffix("/")
    require('?' !in value)
    val body = if ('@' in value) value else un64(value)
    val user = body.substringBeforeLast('@')
    val auth = if (':' in user) user else un64(user)
    val method=auth.substringBefore(':')
    require(method in setOf("aes-128-gcm","aes-256-gcm","chacha20-ietf-poly1305"))
    val password=auth.substringAfter(':',"")
    require(password.length in 4..196 && password.all {it.code in 33..126})
    numericNode(body.substringAfterLast('@'),method,password)
}.getOrNull()

internal fun numericNode(addr:String,method:String,password:String):Node {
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
    return Node(host,port,method,password)
}

fun decodeFeed(body:String):List<Node> {
    val data=if("ss://" in body || "vless://" in body) body else runCatching { un64(body.filterNot(Char::isWhitespace)) }.getOrNull() ?: return emptyList()
    return Regex("(?:ss|vless)://[^\\s\\\"'<>]{12,2500}").findAll(data)
        .mapNotNull{ match ->
            readNode(match.value) ?: if(match.value.startsWith("vless://") &&
                match.value.substringAfter('@').substringBefore(':').all{it.isDigit()||it=='.'})
                    runCatching {parseKey(match.value)?.resolve()}.getOrNull() else null
        }.distinctBy{it.ip}.take(800).toList()
}

val publicServers = MutableStateFlow<List<Node>>(emptyList())
val Profile.shared get() = id.startsWith("pool-")
const val MAX_RELAYS=5
fun Vault.slot() = str("selected","pool-auto").removePrefix("pool-").toIntOrNull()?.takeIf{it in 1..MAX_RELAYS} ?: 0
fun Vault.poolName(i:Int) = if(i in 1..MAX_RELAYS) t("Сервер 0$i","Server 0$i") else t("Автовыбор","Automatic")

private fun download(url:String):List<Node> {
    val c=URL(url).openConnection() as HttpsURLConnection
    try {
        c.instanceFollowRedirects=false
        c.connectTimeout=3100; c.readTimeout=3800
        if(url.startsWith("https://api.github.com/")) c.setRequestProperty("Accept","application/vnd.github.raw+json")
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

// A failed directory and a failed encrypted path need different recovery messages.
class NoDirectory:Exception()
suspend fun findNodes(progress:(Int,Int)->Unit):List<Node> = coroutineScope {
    val feeds=listOf(
        "https://old.shadowmere.akiel.dev/",
        "https://raw.githubusercontent.com/aviamastersgh/vpn-free-russia/main/verified_configs.txt",
        "https://raw.githubusercontent.com/wlunlocker/vpn-configs/main/blacklist_all.txt",
        "https://raw.githubusercontent.com/Surfboardv2ray/TGParse/main/splitted/ss",
        "https://raw.githubusercontent.com/SoliSpirit/v2ray-configs/main/Protocols/ss.txt"
    ).map { url -> async(Dispatchers.IO){ runCatching { download(url) }.getOrDefault(emptyList()) } }.awaitAll().toMutableList()
    if(feeds.drop(1).all{it.isEmpty()}) {
        feeds[1]=withContext(Dispatchers.IO){
            runCatching { download("https://api.github.com/repos/aviamastersgh/vpn-free-russia/contents/verified_configs.txt") }.getOrDefault(emptyList())
        }
    }
    if(BuildConfig.DEBUG) android.util.Log.i("OrbitTest","Candidate counts "+feeds.map{it.size})
    if(feeds.all{it.isEmpty()}) throw NoDirectory()
    val ss=feeds[0].filter{it.method !in listOf("vless","provider")}
    val vless=feeds[1].filter{it.method=="provider"}
    val extra=(feeds[2]+feeds[1]).filter{it.method=="provider" || it.method=="vless"}
    val rest=(feeds[1]+feeds[2]+feeds[3]+feeds[4]).filter{it.method !in listOf("vless","provider")}
    // Mix independent sources. Randomize a small window to avoid a single dead prefix on retry.
    val pools=listOf(ss, vless, extra, rest).map { (it.take(9).shuffled()+it.drop(9)).iterator() }
    val ordered=buildList<Node> {
        repeat(24){
            for(index in listOf(0,1,0,2,3,0,1,3)){
                if(pools[index].hasNext())add(pools[index].next())
            }
        }
    }.distinctBy{it.ip}.take(40)
    val winners=mutableListOf<Node>()
    var tested=0
    for(batch in ordered.chunked(8)){
        ensureActive()
        progress(tested,ordered.size)
        val passed=batch.map { node -> async(Dispatchers.IO) {
            node.ms=Relay.start(-1,node.args())
            node
        }}.awaitAll().filter{it.ms>0}
        tested+=batch.size
        winners.addAll(passed)
        if(winners.size>=2)break
    }
    val sorted=winners.sortedBy{it.ms}
    sorted.take(MAX_RELAYS)
}
