package io.woomi.vpn

import java.net.*
import java.security.MessageDigest
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import org.json.*
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.constructor.SafeConstructor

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
    val datagramOnly get()=protocol=="Hysteria 2"
    fun latency():Int = runCatching {
        if(datagramOnly)return -1 // A TCP handshake cannot measure a QUIC server.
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
    fun opt(key:String)=options[key].orEmpty()
    require(listOf("allowInsecure","insecure","skip-cert-verify","allow_insecure").all{opt(it).lowercase() in listOf("","false","0")})
    if(protocol=="hy2" || protocol=="hysteria2"){
        require(opt("obfs").isEmpty() && opt("pinSHA256").isEmpty() && opt("mport").isEmpty())
        val sni=opt("sni").ifBlank{addr}
        require(publicHost(sni))
        val config=JSONObject().put("protocol","hysteria").put("secret",secret)
            .put("network","hysteria").put("security","tls").put("sni",sni)
        return RouteKey(raw,name,addr,port,"provider",config.toString(),"Hysteria 2")
    }
    if(protocol=="ss"){
        val method=secret.substringBefore(':')
        val pass=secret.substringAfter(':',"")
        if(method in setOf("2022-blake3-aes-128-gcm","2022-blake3-aes-256-gcm","2022-blake3-chacha20-poly1305")){
            val length=if("128" in method)16 else 32
            require(pass.split(':').all{Base64.getDecoder().decode(it).size==length})
            val config=JSONObject().put("protocol","shadowsocks").put("cipher",method)
                .put("secret",pass).put("network","tcp").put("security","none").put("sni",addr)
            return RouteKey(raw,name,addr,port,"provider",config.toString(),"Shadowsocks 2022")
        }
        require(method in setOf("aes-128-gcm","aes-256-gcm","chacha20-ietf-poly1305") && pass.isNotBlank())
        return RouteKey(raw,name,addr,port,method,pass,"Shadowsocks")
    }
    require(protocol in setOf("vless","vmess","trojan"))
    if(protocol!="trojan")require(Regex("(?i)[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}").matches(secret))
    val network=when(val type=opt("type").lowercase()){
        "","raw"->"tcp"; "websocket"->"ws"; "splithttp"->"xhttp"; else->type
    }
    require(network in setOf("tcp","ws","grpc","xhttp","httpupgrade"))
    val security=opt("security").lowercase().ifBlank{when(protocol){"trojan"->"tls";"vmess"->"none";else->""}}
    require(security=="tls" || security=="reality" && protocol=="vless" || security=="none" && protocol=="vmess")
    val cipher=opt("scy").ifBlank{"auto"}
    if(protocol=="vmess")require(cipher in listOf("auto","aes-128-gcm","chacha20-poly1305") && opt("aid") in listOf("","0"))
    val alpn=opt("alpn").split(',').map{it.trim()}.filter{it.isNotEmpty()}
    require(alpn.all{it in listOf("h2","http/1.1","h3")})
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
    val service=opt("serviceName").ifEmpty{if(network=="grpc")path.removePrefix("/") else ""}
    require(service.length<=192 && service.all{it.code in 33..126})
    val fp=opt("fp").ifEmpty{if(security=="reality")"chrome" else ""}
    require(fp in setOf("","chrome","firefox","safari","ios","android","edge","random","randomized","qq","360"))
    val obj=JSONObject().put("protocol",protocol).put("secret",secret).put("network",network)
        .put("security",security).put("sni",sni).put("host",host).put("flow",flow)
        .put("key",opt("pbk")).put("sid",opt("sid")).put("fp",fp).put("path",path)
        .put("service",service).put("mode",opt("mode")).put("cipher",cipher).put("alpn",JSONArray(alpn))
    val desc=when(protocol){"vless"->"VLESS";"vmess"->"VMess";else->"Trojan"}
    return RouteKey(raw,name,addr,port,"provider",obj.toString(),desc+" · "+if(security=="reality")"REALITY" else network.uppercase())
}

fun parseKey(raw:String):RouteKey?=runCatching {
    require(raw.length in 12..16384)
    val protocol=raw.substringBefore("://").lowercase()
    val body=raw.substringAfter("://").substringBefore('#')
    if(protocol=="vmess" && '@' !in body) {
        val j=JSONObject(decode64(body.substringBefore('?')))
        require(j.optInt("aid",0)==0)
        return@runCatching route(raw,j.optString("ps"),protocol,j.getString("id"),j.getString("add"),j.getInt("port"),
            mapOf("type" to j.optString("net"),"security" to j.optString("tls"),"sni" to j.optString("sni"),
                "host" to j.optString("host"),"path" to j.optString("path"),"fp" to j.optString("fp"),
                "serviceName" to j.optString("serviceName"),"alpn" to j.optString("alpn"),
                "scy" to j.optString("scy"),"allowInsecure" to j.optString("allowInsecure"),
                "insecure" to j.optString("insecure"),"skip-cert-verify" to j.optString("skip-cert-verify")))
    }
    val name=decoded(raw.substringAfter('#',""))
    val opts=mutableMapOf<String,String>()
    body.substringAfter('?', "").split('&').filter{it.isNotEmpty()}.forEach {
        val k=when(val key=decoded(it.substringBefore('='))){
            "serverName","peer"->"sni";"publicKey"->"pbk";"shortId"->"sid";"network"->"type"
            "fingerprint"->"fp";"service_name"->"serviceName";else->key
        }
        require(k !in opts)
        opts[k]=decoded(it.substringAfter('=',""))
    }
    require("plugin" !in opts)
    val a=body.substringBefore('?').removeSuffix("/")
    val auth=if(protocol=="ss" && '@' !in a)decode64(a) else a
    require('@' in auth)
    val secret=decoded(auth.substringBeforeLast('@')).let{if(protocol=="ss" && ':' !in it)decode64(it) else it}
    val endpoint=auth.substringAfterLast('@').let{if(':' !in it && protocol in listOf("hysteria2","hy2","trojan"))"$it:443" else it}
    route(raw,name,protocol,secret,endpoint.substringBefore(':'),endpoint.substringAfter(':').toInt(),opts)
}.getOrNull()

// Decode a narrow subset of Xray subscription JSON. Never forward provider JSON to the engine.
private fun jsonLinks(text:String):List<String>{
    val arr=if(text.startsWith("["))JSONArray(text) else JSONArray().put(JSONObject(text))
    val links=mutableListOf<String>()
    for(i in 0 until minOf(arr.length(),400)){
        val cfg=arr.optJSONObject(i)?:continue
        val out=cfg.optJSONArray("outbounds")?:cfg.optJSONArray("proxies")?:JSONArray().put(cfg)
        for(j in 0 until minOf(out.length(),800)){
            if(links.size>=800)return links
            runCatching {
                val o=out.getJSONObject(j)
                if(o.has("server") && o.has("type")){
                    links.add(clientLink(o))
                    return@runCatching
                }
                val protocol=o.getString("protocol")
                if(protocol=="shadowsocks"){
                    val settings=o.getJSONObject("settings")
                    val ss=settings.optJSONArray("servers")?.getJSONObject(0)?:settings
                    links.add(clientLink(JSONObject().put("type","ss").put("server",ss.getString("address"))
                        .put("port",ss.getInt("port")).put("cipher",ss.getString("method"))
                        .put("password",ss.getString("password")).put("tag",o.optString("tag"))))
                    return@runCatching
                }
                require(protocol in setOf("vless","trojan","vmess"))
                val st=o.optJSONObject("streamSettings")?:JSONObject()
                val security=st.optString("security","none")
                val tls=st.optJSONObject(security+"Settings")?:JSONObject()
                val type=st.optString("network","tcp")
                val transport=st.optJSONObject(type+"Settings")?:JSONObject()
                val settings=o.getJSONObject("settings")
                val server=(settings.optJSONArray(if(protocol=="trojan")"servers" else "vnext")?.getJSONObject(0))?:settings
                val user=server.optJSONArray("users")?.getJSONObject(0)?:server
                fun enc(s:String)=URLEncoder.encode(s,"UTF-8").replace("+","%20")
                val opts=mapOf("scy" to user.optString("security"),"aid" to user.optString("alterId"),
                    "alpn" to tls.optJSONArray("alpn")?.join(",")?.replace("\"","").orEmpty(),"type" to type,"security" to security,"flow" to user.optString("flow"),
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
    }
    return links
}

// Read node fields only. Provider rules, file names and executable extensions never reach Xray.
private fun clientLink(o:JSONObject):String {
    fun enc(s:String)=URLEncoder.encode(s,"UTF-8").replace("+","%20")
    val proto=o.getString("type").lowercase().let{if(it=="shadowsocks")"ss" else it}
    require(proto in setOf("vless","vmess","ss","trojan","hy2","hysteria2"))
    require(o.optString("plugin").isBlank() && o.optString("obfs").isBlank() && o.optString("detour").isBlank())
    val address=o.getString("server")
    require(publicHost(address))
    val port=if(o.has("port"))o.getInt("port") else o.getInt("server_port")
    val secret=when(proto){
        "vless","vmess"->o.getString("uuid")
        "ss"->o.optString("cipher",o.optString("method"))+":"+o.getString("password")
        else->o.getString("password")
    }
    val tls=o.optJSONObject("tls")?:JSONObject()
    val reality=tls.optJSONObject("reality")?:o.optJSONObject("reality-opts")
    val tr=o.optJSONObject("transport")?:JSONObject()
    val ws=o.optJSONObject("ws-opts")?:tr
    val grpc=o.optJSONObject("grpc-opts")?:tr
    val net=o.optString("network",tr.optString("type","tcp"))
    val secure=tls.optBoolean("enabled",o.optBoolean("tls",proto!="vmess" && proto!="vless"))
    require(!tls.optBoolean("insecure") && !o.optBoolean("insecure") && !o.optBoolean("skip-cert-verify"))
    val isReality=reality?.optBoolean("enabled",true)==true
    val opts=mapOf("type" to net,"security" to if(isReality)"reality" else if(secure)"tls" else "none",
        "sni" to o.optString("servername",o.optString("sni",tls.optString("server_name"))),
        "fp" to o.optString("client-fingerprint",tls.optJSONObject("utls")?.optString("fingerprint").orEmpty()),
        "sid" to reality?.optString("short-id",reality.optString("short_id")).orEmpty(),
        "pbk" to reality?.optString("public-key",reality.optString("public_key")).orEmpty(),
        "flow" to o.optString("flow"),"scy" to o.optString("cipher",o.optString("security")),
        "aid" to o.optString("alterId",o.optString("alter_id")),
        "path" to ws.optString("path"),"host" to ws.optJSONObject("headers")?.optString("Host").orEmpty(),
        "serviceName" to grpc.optString("grpc-service-name",grpc.optString("service_name")))
    val params=opts.filterValues{it.isNotEmpty()}.entries.joinToString("&"){it.key+"="+enc(it.value)}
    return "$proto://"+enc(secret)+"@$address:$port?"+params+"#"+enc(o.optString("name",o.optString("tag")))
}

private val yamlSection=Regex("(?m)^proxies\\s*:")
private fun clashLinks(body:String):List<String>{
    val limits=LoaderOptions().apply{
        codePointLimit=2_500_000
        maxAliasesForCollections=0
        nestingDepthLimit=24
        isAllowDuplicateKeys=false
    }
    val root=Yaml(SafeConstructor(limits)).load<Any>(body) as? Map<*,*> ?:return emptyList()
    val proxies=root["proxies"] as? List<*> ?:return emptyList()
    return proxies.take(800).mapNotNull{proxy->
        runCatching{clientLink(JSONObject(proxy as Map<*,*>))}.getOrNull()
    }
}

fun unwrapLink(text:String):String {
    val s=text.trim().removePrefix("\uFEFF").trim()
    val prefix=listOf("happ://add/","happ://import/","v2rayng://install-config?url=",
        "clash://install-config?url=","sing-box://import-remote-profile?url=","woomi://import?url=")
        .firstOrNull{s.startsWith(it,true)}?:return s
    val value=s.drop(prefix.length)
    return if("://" in value.substringBefore('?'))value else decoded(value.substringBefore('&'))
}

fun subscriptionLinks(data:String):List<String>{
    val raw=unwrapLink(data)
    val body=if("://" in raw || raw.startsWith("[") || raw.startsWith("{") || yamlSection.containsMatchIn(raw))raw
        else decode64(raw).trim().removePrefix("\uFEFF")
    if(body.startsWith("{")||body.startsWith("["))return jsonLinks(body)
    if(yamlSection.containsMatchIn(body))return clashLinks(body)
    return body.lineSequence().map{it.trim()}.filter{"://" in it && !it.startsWith("#")}.take(800).toList()
}

class RemoteWireGuard(val config:String):Exception()
fun wireGuardText(text:String):String?{
    val raw=text.trim().removePrefix("\uFEFF")
    if(raw.contains("[Interface]",true) && raw.contains("[Peer]",true))return raw
    if(!raw.startsWith("wg://",true) && !raw.startsWith("wireguard://",true))return null
    val body=raw.substringAfter("://").substringBefore('#')
    if('@' !in body)return decode64(body)
    fun field(value:String)=decoded(value).also{v->require(v.none{it.isISOControl()})}
    val options=body.substringAfter('?', "").split('&').associate{
        it.substringBefore('=').lowercase() to field(it.substringAfter('=',""))
    }
    val endpoint=field(body.substringAfterLast('@').substringBefore('?').removeSuffix("/"))
    val privateKey=field(body.substringBefore('@'))
    val address=requireNotNull(options["address"]?:options["ip"])
    val pub=requireNotNull(options["publickey"]?:options["public_key"]?:options["pubkey"])
    return buildString{
        appendLine("[Interface]")
        appendLine("PrivateKey = $privateKey")
        appendLine("Address = $address")
        options["dns"]?.let{appendLine("DNS = $it")}
        options["mtu"]?.let{appendLine("MTU = $it")}
        appendLine("[Peer]")
        appendLine("PublicKey = $pub")
        (options["presharedkey"]?:options["psk"])?.let{appendLine("PresharedKey = $it")}
        appendLine("Endpoint = $endpoint")
        appendLine("AllowedIPs = "+(options["allowedips"]?:options["allowed_ips"]?:"0.0.0.0/0, ::/0"))
        options["keepalive"]?.let{appendLine("PersistentKeepalive = $it")}
    }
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
    require(s.length<=4096 && u.scheme.equals("https",true) && u.userInfo==null && (u.port==-1 || u.port in 1..65535) && publicHost(u.host))
    s
}.getOrDefault("")

class EmptySubscription:Exception()
class ProviderError(val status:Int):Exception()
fun parseSubscription(input:String,data:String,info:String="",title:String="",website:String=""):Subscription {
    val candidates=try{subscriptionLinks(data)}catch(_:StackOverflowError){throw EmptySubscription()}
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
    val input=unwrapLink(text)
    require(input.length in 10..1_500_000)
    if(!input.startsWith("https://",true)) return parseSubscription(input,input)
    require(safeWeb(input).isNotBlank())
    val start=URL(input)
    var url=start
    repeat(4){
        require(InetAddress.getAllByName(url.host).all{ !it.isLoopbackAddress && !it.isSiteLocalAddress &&
            !it.isAnyLocalAddress && !it.isLinkLocalAddress && !it.isMulticastAddress && (it !is Inet4Address || publicHost(it.hostAddress.orEmpty()))})
        val c=url.openConnection(java.net.Proxy.NO_PROXY) as HttpsURLConnection
        try {
            c.connectTimeout=6500;c.readTimeout=8500;c.instanceFollowRedirects=false;c.useCaches=false
            c.setRequestProperty("User-Agent","Woomi/2.0.2 (Android)")
            c.setRequestProperty("Accept","text/plain, application/json, application/yaml, */*")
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
                wireGuardText(body)?.let{throw RemoteWireGuard(it)}
                return parseSubscription(input,body,header("subscription-userinfo"),header("profile-title"),
                    header("profile-web-page-url").ifEmpty{header("support-url")})
            }
        }finally{c.disconnect()}
    }
    throw EmptySubscription()
}
