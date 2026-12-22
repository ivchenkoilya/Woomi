package io.woomi.vpn

import android.content.*
import android.security.keystore.*
import android.util.Base64
import com.wireguard.config.*
import java.net.*
import java.security.KeyStore
import java.util.*
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.*
import org.json.*

class Vault(private val context: Context) {
    private val disk = context.getSharedPreferences("private", Context.MODE_PRIVATE)
    init {
        // Old public slots were transient. Only remove their saved selection and consent.
        val selected = disk.getString("selected", "").orEmpty()
        if (selected.startsWith("pool-") || disk.contains("poolConsent")) {
            val edit = disk.edit().remove("poolConsent")
            if (selected.startsWith("pool-")) edit.remove("selected").remove("best")
            edit.apply()
        }
    }
    val version = MutableStateFlow(0)
    private val alias = "woomi.v1"
    private val key: SecretKey
        get() {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return (ks.getKey(alias, null) as? SecretKey)
                ?: KeyGenerator.getInstance("AES", "AndroidKeyStore")
                    .apply {
                        init(
                            KeyGenParameterSpec.Builder(
                                    alias,
                                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                                )
                                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                                .build()
                        )
                    }
                    .generateKey()
        }

    private fun seal(id: String, s: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key)
        c.updateAAD(id.toByteArray())
        return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }

    private fun open(id: String): String {
        val b = Base64.decode(str(id), Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, b, 0, 12))
        c.updateAAD(id.toByteArray())
        return String(c.doFinal(b, 12, b.size - 12), Charsets.UTF_8)
    }

    // Device-only and explicitly unverified. Never sent as a credential.
    @Synchronized fun localAddress():String = if(str("local.address").isEmpty()) "" else open("local.address")
    @Synchronized fun saveLocal(email:String) {
        val edit=disk.edit()
        if(email.isEmpty()) edit.remove("local.address")
        else edit.putString("local.address",seal("local.address",email))
        check(edit.commit())
        version.update{it+1}
    }

    @Synchronized fun identity(): JSONObject? =
        if (str("id.v1").isEmpty()) null else JSONObject(open("id.v1"))

    @Synchronized fun identity(value: JSONObject?) {
        val edit = disk.edit()
        if (value == null) {
            edit.remove("id.v1").remove("wg$FREE_ID").remove("until-$FREE_ID").remove("device.key")
            if(str("selected")==FREE_ID)edit.remove("selected")
        }
        else edit.remove("local.address").putString("id.v1", seal("id.v1",value.toString()))
        check(edit.commit())
        version.update { it+1 }
    }

    fun str(k: String, d: String = "") = disk.getString(k, d) ?: d

    fun yes(k: String, d: Boolean = false) = disk.getBoolean(k, d)

    fun num(k: String, d: Int = 0) = disk.getInt(k, d)

    fun set(k: String) = disk.getStringSet(k, null)?.toSet().orEmpty()

    fun put(k: String, v: Any) {
        val e = disk.edit()
        when (v) {
            is String -> e.putString(k, v)
            is Int -> e.putInt(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
            else -> error("Unsupported type")
        }
        e.apply()
        version.update { it + 1 }
    }

    val ru
        get() =
            when (str("lang")) {
                "ru" -> true
                "en" -> false
                else -> context.resources.configuration.locales[0].language != "en"
            }

    fun t(a: String, b: String) = if (ru) a else b

    fun list(): List<Profile> =
        set("ids")
            .mapNotNull { id ->
                runCatching {
                        val o = JSONObject(str("meta$id"))
                        Profile(
                            id,
                            o.getString("name"),
                            o.getString("host"),
                            o.getLong("added"),
                            o.getBoolean("partial"),
                        )
                    }
                    .getOrNull()
            }
            .sortedByDescending { it.added }

    fun selected():Profile? {
        val id=str("selected")
        if(id==FREE_ID && signedIn())
            return Profile(id,finland()+" · "+helsinki(),HELSINKI,0,false)
        if(BuildConfig.PERSONAL && id.startsWith("sub-") && id.substringBeforeLast('-') in set("subs"))
            return Profile(id,str("subTitle","VPN"),"",0,false)
        return list().find { it.id == id }
    }

    fun consent() = if (selected()?.imported == true) "providerConsent" else "disclosure"

    fun subscription(id:String):Subscription {
        require(id in set("subs"))
        return Subscription(id,JSONObject(open(id)))
    }
    @Synchronized fun saveBook(book:Subscription){
        val id=book.id
        val ids=set("subs")
        require(ids.size<24 || id in ids)
        val edit=disk.edit().putStringSet("subs",ids+id).putString(id,seal(id,book.json.toString()))
        val selected=str("selected")
        if(selected.startsWith("$id-") || id !in ids && !state.value.phase.busy()){
            val key=book.keys.firstOrNull{book.keyId(it)==selected} ?: book.keys.first()
            edit.putString("selected",book.keyId(key)).putString("subTitle",key.title)
                .putString("subProtocol",key.protocol).putBoolean("best",false)
        }
        edit.apply()
        version.update{it+1}
    }
    fun choose(book:Subscription,key:RouteKey){
        disk.edit().putString("selected",book.keyId(key)).putString("subTitle",key.title)
            .putString("subProtocol",key.protocol).putBoolean("best",false).apply()
        version.update{it+1}
    }
    @Synchronized fun deleteBook(id:String){
        require(id in set("subs"))
        val edit=disk.edit().remove(id).putStringSet("subs",set("subs")-id)
        if(str("selected").startsWith("$id-"))edit.putString("selected","").remove("subTitle").remove("subProtocol")
        edit.apply()
        version.update{it+1}
    }

    @Synchronized fun managedKey():com.wireguard.crypto.KeyPair {
        if(str("device.key").isEmpty()){
            val pair=com.wireguard.crypto.KeyPair()
            check(disk.edit().putString("device.key",seal("device.key",pair.privateKey.toBase64())).commit())
            return pair
        }
        return com.wireguard.crypto.KeyPair(com.wireguard.crypto.Key.fromBase64(open("device.key")))
    }
    @Synchronized fun saveFree(raw:String,until:String,device:String){
        check(identity()?.getJSONObject("profile")?.getString("device")==device)
        check(disk.edit().putString("wg$FREE_ID",seal("wg$FREE_ID",parseWG(raw).toWgQuickString()))
            .putString("until-$FREE_ID",until).commit())
        version.update{it+1}
    }
    fun freeReady(margin:Long=0)=signedIn() && disk.contains("wg$FREE_ID") &&
        runCatching { java.time.Instant.parse(str("until-$FREE_ID")).isAfter(java.time.Instant.now().plusSeconds(margin)) }.getOrDefault(false)
    fun validLease(id:String)=if(id==FREE_ID)freeReady() else str("until-"+id).let{it.isBlank() || java.time.Instant.parse(it).isAfter(java.time.Instant.now())}
    fun config(id: String):Config {
        check(validLease(id))
        return parseWG(open("wg$id"))
    }

    @Synchronized
    fun save(text: String, name: String, replace: String?): String {
        val conf = parseWG(text)
        val host = conf.peers.first().endpoint.get().host.lowercase()
        val id = replace?.takeIf { it in set("ids") } ?: UUID.randomUUID().toString()
        val meta =
            JSONObject()
                .put("name", name.trim().take(40).ifBlank { host })
                .put("host", host)
                .put("added", System.currentTimeMillis())
                .put("partial", !full(conf))
        check(
            disk
                .edit()
                .putString("wg$id", seal("wg$id", conf.toWgQuickString()))
                .putString("meta$id", meta.toString())
                .putStringSet("ids", set("ids") + id)
                .putString("selected", id)
                .putBoolean("best", false)
                .putBoolean("disclosure", false)
                .remove("rtt$id")
                .commit()
        )
        version.update { it + 1 }
        return id
    }

    @Synchronized
    fun delete(id: String) {
        val e =
            disk
                .edit()
                .remove("wg$id").remove("until-"+id)
                .remove("meta$id")
                .remove("rtt$id")
                .putStringSet("ids", set("ids") - id)
                .putStringSet("fav", set("fav") - id)
        if (id == str("selected")) e.putString("selected","")
        e.apply()
        version.update { it + 1 }
    }

    fun visits(): List<Visit> =
        JSONArray(str("visits", "[]")).let { a ->
            List(a.length()) {
                val r = a.getJSONArray(it)
                Visit(r.getLong(0), r.getLong(1), r.getLong(2), r.getLong(3), r.optString(4), r.optInt(5,-1), r.optString(6))
            }
        }

    @Synchronized
    fun record(v: Visit) {
        if (!yes("history", true)) return
        val arr = JSONArray()
        (listOf(v) + visits()).take(60).forEach {
            arr.put(JSONArray(listOf(it.date, it.seconds, it.down, it.up, it.server, it.latency, it.id)))
        }
        put("visits", arr.toString())
    }

    fun wipe() {
        check(disk.edit().clear().commit())
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            deleteEntry(alias)
        }
        version.update { it + 1 }
    }
}

fun full(c: Config) =
    c.peers.any { p -> p.allowedIps.any { it.address is Inet4Address && it.mask == 0 } }

fun parseWG(input: String): Config {
    require(input.length in 1..65536 && !input.contains('\u0000'))
    val c = Config.parse(input.removePrefix("\uFEFF").byteInputStream())
    require(
        c.peers.isNotEmpty() &&
            c.peers.size <= 16 &&
            c.peers.all {
                it.endpoint.isPresent &&
                    !it.endpoint.get().host.isNullOrBlank() &&
                    it.endpoint.get().port > 0 &&
                    it.allowedIps.isNotEmpty()
            }
    )
    val i = c.`interface`
    require(
        i.addresses.isNotEmpty() &&
            i.includedApplications.isEmpty() &&
            i.excludedApplications.isEmpty()
    )
    require(i.mtu.orElse(1280) in 576..9000)
    require(c.peers.map { it.publicKey }.distinct().size == c.peers.size)
    require(
        c.peers.count { peer ->
            peer.allowedIps.any { it.address is Inet4Address && it.mask == 0 }
        } <= 1
    )
    require(c.peers.sumOf { it.allowedIps.size } <= 512)
    return c
}
