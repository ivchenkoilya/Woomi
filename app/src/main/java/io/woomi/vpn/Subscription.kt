package io.woomi.vpn

import java.net.*
import java.security.MessageDigest
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import org.json.*

val Profile.imported get()=id.startsWith("sub-")
private fun digest(value:String)=MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).take(12)
    .joinToString(""){ "%02x".format(it.toInt() and 255) }
private fun clean(text:String)=text.filter{ !it.isISOControl() && it !in '\u202A'..'\u202E' && it !in '\u2066'..'\u2069' }.trim().take(72)
private fun decoded(text:String)=URLDecoder.decode(text.replace("+","%2B"),"UTF-8")
private fun decode64(text:String)=String(Base64.getDecoder().decode(text.filterNot{it.isWhitespace()}.replace('-','+').replace('_','/')),Charsets.UTF_8)
private val hostname=Regex("""(?i)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}""")
private fun publicHost(host:String):Boolean {
    if(host.length>253) return false
    return if(hostname.matches(host)) !host.endsWith(".local",true) && !host.endsWith(".localhost",true)
        else runCatching{numericNode("$host:443","test","");true}.getOrDefault(false)
}

class RouteKey(val raw:String, val title:String,val address:String,val port:Int,val method:String,
               private val credentials:String,val protocol:String) {
    val id=digest(raw.substringBefore('#'))
    fun resolve():Node {
        val ip=if(hostname.matches(address)) InetAddress.getAllByName(address).asSequence()
            .filterIsInstance<Inet4Address>().mapNotNull{it.hostAddress}.firstOrNull{publicHost(it)}
            ?: throw UnknownHostException() else address
        return numericNode("$ip:$port",method,credentials).also{it.kind=protocol}
    }
    fun latency():Int = runCatching {
        val server=resolve()
        val before=System.nanoTime()
        Socket(Proxy.NO_PROXY).use{it.connect(InetSocketAddress(server.ip,port),2500)}
        ((System.nanoTime()-before)/1_000_000L).toInt().coerceAtLeast(1)
    }.getOrDefault(-1)
}

private fun route(raw:String,title:String,protocol:String,secret:String,addr:String,port:Int,
                  options:Map<String,String>):RouteKey {
    require(port in 1..65535 && publicHost(addr))
    require(secret.isNotEmpty() && secret.length<=256 && secret.all{it.code in 33..126})
    val name=clean(title).ifBlank{"$addr · $port"}
    if(protocol=="ss"){
        val method=secret.substringBefore(':')
        val pass=secret.substringAfter(':',"")
        require(method in setOf("aes-128-gcm","aes-256-gcm","chacha20-ietf-poly1305") && pass.isNotBlank())
        return RouteKey(raw,name,addr,port,method,pass,"Shadowsocks")
    }
    require(protocol in setOf("vless","vmess","trojan"))
    if(protocol!="trojan")require(Regex("(?i)[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}").matches(secret))
    fun opt(key:String)=options[key].orEmpty()
    val network=opt("type").ifBlank{"tcp"}.let{if(it=="raw")"tcp" else it}
    require(network in setOf("tcp","ws","grpc","xhttp","httpupgrade"))
    val security=opt("security").ifBlank{if(protocol=="trojan")"tls" else ""}
    require(security=="tls" || security=="reality" && protocol=="vless")
    require(listOf("allowInsecure","insecure","skip-cert-verify").all{opt(it) in listOf("","false","0")})
    val flow=opt("flow")
    require(flow=="" || (protocol=="vless" && network=="tcp" && flow=="xtls-rprx-vision"))
    if(protocol=="vless")require(opt("encryption") in listOf("","none"))
    require(opt("headerType") in listOf("","none"))
    val host=opt("host")
    val sni=opt("sni").ifEmpty{host.ifEmpty{addr}}
    require(publicHost(sni) && (host.isEmpty()||publicHost(host)))
    if(security=="reality"){
        require(Regex("[A-Za-z0-9_-]{43}").matches(opt("pbk")))
        require(Regex("(?i)([a-f0-9]{2}){0,8}").matches(opt("sid")))
    }
    val path=opt("path").ifEmpty{"/"}
    require(path.startsWith('/') && !path.startsWith("//") && path.length<=1024 &&
        path.all{it.code in 33..126 && it!='\\' && it!='#'})
    val service=opt("serviceName")
    require(service.length<=192 && service.all{it.code in 33..126})
    val fp=opt("fp").ifEmpty{if(security=="reality")"chrome" else ""}
    require(fp in setOf("","chrome","firefox","safari","ios","android","edge","random","randomized","qq","360"))
    val obj=JSONObject().put("protocol",protocol).put("secret",secret).put("network",network)
        .put("security",security).put("sni",sni).put("host",host).put("flow",flow)
        .put("key",opt("pbk")).put("sid",opt("sid")).put("fp",fp).put("path",path)
        .put("service",service).put("mode",opt("mode"))
    val desc=when(protocol){"vless"->"VLESS";"vmess"->"VMess";else->"Trojan"}
    return RouteKey(raw,name,addr,port,"provider",obj.toString(),desc+" · "+if(security=="reality")"REALITY" else network.uppercase())
}

fun parseKey(raw:String):RouteKey?=runCatching {
    require(raw.length in 12..16384)
    val protocol=raw.substringBefore("://").lowercase()
    val body=raw.substringAfter("://").substringBefore('#')
    if(protocol=="vmess") {
        val j=JSONObject(decode64(body))
        require(j.optInt("aid",0)==0)
        return@runCatching route(raw,j.optString("ps"),protocol,j.getString("id"),j.getString("add"),j.getInt("port"),
            mapOf("type" to j.optString("net"),"security" to j.optString("tls"),"sni" to j.optString("sni"),
                "host" to j.optString("host"),"path" to j.optString("path"),"fp" to j.optString("fp"),
                "allowInsecure" to j.optString("allowInsecure")))
    }
    val name=decoded(raw.substringAfter('#',""))
    val opts=mutableMapOf<String,String>()
    body.substringAfter('?', "").split('&').filter{it.isNotEmpty()}.forEach {
        val k=it.substringBefore('=')
        require(k !in opts)
        opts[k]=decoded(it.substringAfter('=',""))
    }
    require("plugin" !in opts)
    val a=body.substringBefore('?').removeSuffix("/")
    val auth=if(protocol=="ss" && '@' !in a)decode64(a) else a
    require('@' in auth)
    val secret=decoded(auth.substringBeforeLast('@')).let{if(protocol=="ss" && ':' !in it)decode64(it) else it}
    val endpoint=auth.substringAfterLast('@')
    route(raw,name,protocol,secret,endpoint.substringBefore(':'),endpoint.substringAfter(':').toInt(),opts)
}.getOrNull()

// Decode a narrow subset of Xray subscription JSON. Never forward provider JSON to the engine.
private fun jsonLinks(text:String):List<String>{
    val arr=if(text.startsWith("["))JSONArray(text) else JSONArray().put(JSONObject(text))
    val links=mutableListOf<String>()
    for(i in 0 until minOf(arr.length(),400)){
        val cfg=arr.optJSONObject(i)?:continue
        val out=cfg.optJSONArray("outbounds")?:continue
        for(j in 0 until minOf(out.length(),50)) runCatching {
            val o=out.getJSONObject(j)
            val protocol=o.getString("protocol")
            require(protocol=="vless"||protocol=="trojan")
            val st=o.getJSONObject("streamSettings")
            val security=st.getString("security")
            val tls=st.getJSONObject(security+"Settings")
            val type=st.optString("network","tcp")
            val transport=st.optJSONObject(type+"Settings")?:JSONObject()
            val settings=o.getJSONObject("settings")
            val server=(settings.optJSONArray(if(protocol=="trojan")"servers" else "vnext")?.getJSONObject(0))?:settings
            val user=server.optJSONArray("users")?.getJSONObject(0)?:server
            fun enc(s:String)=URLEncoder.encode(s,"UTF-8").replace("+","%20")
            val opts=mapOf("type" to type,"security" to security,"flow" to user.optString("flow"),
                "sni" to tls.optString("serverName"),"pbk" to tls.optString("publicKey",tls.optString("password")),
                "sid" to tls.optString("shortId"),"fp" to tls.optString("fingerprint"),"allowInsecure" to tls.optString("allowInsecure"),
                "encryption" to user.optString("encryption"),"serviceName" to transport.optString("serviceName"),
                "host" to transport.optString("host").ifEmpty{transport.optJSONObject("headers")?.optString("Host").orEmpty()},
                "path" to transport.optString("path"),"mode" to transport.optString("mode"))
            val secret=user.getString(if(protocol=="trojan")"password" else "id")
            val label=cfg.optString("remarks").ifEmpty{o.optString("tag")}
            links.add(protocol+"://"+enc(secret)+"@"+server.getString("address")+":"+server.getInt("port")+"?"+
                opts.entries.joinToString("&"){it.key+"="+enc(it.value)}+"#"+enc(label))
        }
    }
    return links
}

fun subscriptionLinks(data:String):List<String>{
    val raw=data.trim().removePrefix("\uFEFF").trim()
    val body=if("://" in raw || raw.startsWith("[") || raw.startsWith("{"))raw else decode64(raw).trim()
    if(body.startsWith("{")||body.startsWith("["))return jsonLinks(body)
    return body.lineSequence().map{it.trim()}.filter{"://" in it && !it.startsWith("#")}.take(800).toList()
}

class Subscription(val id:String,val json:JSONObject) {
    val source=json.getString("url")
    val title=json.getString("title")
    val website=json.optString("web")
    val keys=json.getJSONArray("keys").let { a -> List(a.length()){a.getString(it)}.mapNotNull(::parseKey) }
    val updated=json.getLong("updated")
    val skipped=json.optInt("skipped")
    val total=json.optLong("total",-1)
    val used=json.optLong("used",-1)
    val expires=json.optLong("expires",-1)
    fun keyId(k:RouteKey)="$id-"+k.id
}

private fun safeWeb(s:String):String=runCatching{
    val u=URI(s)
    require(s.length<=4096 && u.scheme=="https" && u.userInfo==null && (u.port==-1 || u.port in 1..65535) && publicHost(u.host))
    s
}.getOrDefault("")

class EmptySubscription:Exception()
class ProviderError(val status:Int):Exception()
fun parseSubscription(input:String,data:String,info:String="",title:String="",website:String=""):Subscription {
    val candidates=subscriptionLinks(data)
    val routes=candidates.mapNotNull(::parseKey).distinctBy{it.id}.take(300)
    if(routes.isEmpty())throw EmptySubscription()
    val url=safeWeb(input)
    val site=if(url.isEmpty())"" else URL(url).host
    val friendly=if(title.startsWith("base64:",true))runCatching{decode64(title.substringAfter(':'))}.getOrDefault("") else title
    val limits=info.split(';').associate{ it.substringBefore('=').trim().lowercase() to
        it.substringAfter('=',"").trim().toLongOrNull()?.takeIf{v->v>=0} }
    val usage=if(limits["download"]==null && limits["upload"]==null)-1L else Math.addExact(limits["download"]?:0L,limits["upload"]?:0L)
    val obj=JSONObject().put("url",url).put("title",clean(friendly).ifBlank{site.ifEmpty{"VPN · "+routes.first().protocol}})
        .put("web",safeWeb(website).ifEmpty{if(site.isBlank())"" else "https://$site/"})
        .put("updated",System.currentTimeMillis()).put("total",limits["total"]?:-1L).put("used",usage)
        .put("expires",limits["expire"]?:-1L).put("skipped",candidates.size-routes.size)
        .put("keys",JSONArray(routes.map{it.raw}))
    return Subscription("sub-"+digest(input),obj)
}

fun fetchSubscription(text:String):Subscription {
    val input=text.trim()
    require(input.length in 10..1_500_000)
    if(!input.startsWith("https://")) return parseSubscription(input,input)
    require(safeWeb(input).isNotBlank())
    val start=URL(input)
    var url=start
    repeat(4){
        require(InetAddress.getAllByName(url.host).all{ !it.isLoopbackAddress && !it.isSiteLocalAddress &&
            !it.isAnyLocalAddress && !it.isLinkLocalAddress && !it.isMulticastAddress && (it !is Inet4Address || publicHost(it.hostAddress.orEmpty()))})
        val c=url.openConnection(java.net.Proxy.NO_PROXY) as HttpsURLConnection
        try {
            c.connectTimeout=6500;c.readTimeout=8500;c.instanceFollowRedirects=false;c.useCaches=false
            c.setRequestProperty("User-Agent","Woomi/2.0.0 (Android)")
            c.setRequestProperty("Accept","text/plain, application/json")
            val code=c.responseCode
            if(code in listOf(301,302,303,307,308)){
                val next=URL(url,requireNotNull(c.getHeaderField("Location")))
                require(next.host.equals(start.host,true) && safeWeb(next.toString()).isNotBlank())
                url=next
            } else {
                if(code!=200)throw ProviderError(code)
                val body=c.inputStream.buffered().use{stream->
                    val out=java.io.ByteArrayOutputStream()
                    val buf=ByteArray(8192)
                    while(true){
                        val n=stream.read(buf);if(n<0)break
                        require(out.size()+n<=2_500_000)
                        out.write(buf,0,n)
                    }
                    out.toString("UTF-8")
                }
                fun header(k:String)=c.getHeaderField(k).orEmpty().trim()
                return parseSubscription(input,body,header("subscription-userinfo"),header("profile-title"),
                    header("profile-web-page-url").ifEmpty{header("support-url")})
            }
        }finally{c.disconnect()}
    }
    throw EmptySubscription()
}
