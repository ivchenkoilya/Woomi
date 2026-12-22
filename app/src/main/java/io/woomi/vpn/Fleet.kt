package io.woomi.vpn

import android.os.SystemClock
import java.net.URL
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

// Public directory entry, also shown on a cold start without connectivity.
// The address alone never grants access. No peer credentials ship with the app.
const val HELSINKI = "2.26.87.140"
const val FREE_ID = "fleet-fi"
private const val REST = "https://zxwdodxtyineutmmwqfo.supabase.co/rest/v1/rpc/"
private const val PUBLISHABLE = "sb_publishable_b07ab6_kUnR126vruzySeA_l3Qfn3IT"

fun Vault.finland() = t("Финляндия","Finland")
fun Vault.helsinki() = t("Хельсинки","Helsinki")
fun Vault.signedIn() = str("id.v1").isNotEmpty()

internal fun fleetCall(method:String, data:JSONObject, token:String=""):JSONObject {
    val c=URL(REST+method).openConnection(java.net.Proxy.NO_PROXY) as HttpsURLConnection
    try {
        c.instanceFollowRedirects=false
        c.useCaches=false
        c.connectTimeout=4500
        c.readTimeout=6500
        c.requestMethod="POST"
        c.doOutput=true
        c.setRequestProperty("apikey",PUBLISHABLE)
        c.setRequestProperty("Content-Type","application/json")
        if(token.isNotBlank()) c.setRequestProperty("Authorization","Bearer $token")
        c.outputStream.use{it.write(data.toString().toByteArray())}
        if(c.responseCode==401) throw IdError("session")
        check(c.responseCode==200)
        return c.inputStream.bufferedReader().use{JSONObject(it.readText())}
    } finally { c.disconnect() }
}

private val enrollLock=Mutex()
internal suspend fun Vault.ensureFree(force:Boolean=false):String = withContext(Dispatchers.IO) {
    enrollLock.withLock {
        if(!signedIn())return@withLock "session"
        if(!force && freeReady(3600))return@withLock "ready"
        val pair=managedKey()
        val key=pair.publicKey.toBase64()
        val start=SystemClock.elapsedRealtime()
        try {
            while(SystemClock.elapsedRealtime()-start<14500){
                val r=account("free",JSONObject().put("client_key",key))
                when(val status=r.getString("state")){
                    "pending" -> delay(950)
                    "ready" -> {
                        val ip=r.getInt("slot").also{require(it in 3..254)}
                        val pub=com.wireguard.crypto.Key.fromBase64(r.getString("server_key")).toBase64()
                        val until=Instant.parse(r.getString("until"))
                        require(until.isAfter(Instant.now()))
                        val raw="""[Interface]
PrivateKey = ${pair.privateKey.toBase64()}
Address = 10.117.0.$ip/32
DNS = 1.1.1.1, 9.9.9.9
MTU = 1280
[Peer]
PublicKey = $pub
Endpoint = $HELSINKI:51820
AllowedIPs = 0.0.0.0/0, ::/0
PersistentKeepalive = 25
"""
                        saveFree(raw,until.toString(),r.getString("device"))
                        return@withLock "ready"
                    }
                    else -> return@withLock status
                }
            }
            "pending"
        } catch(e:CancellationException){throw e}
        catch(e:IdError){e.code}
        catch(_:Exception){if(freeReady())"ready" else "offline"}
    }
}

// Ping the actual public endpoint on this phone. Never pass user input to a shell.
internal suspend fun pingHelsinki():Int?=withContext(Dispatchers.IO){
    val proc=runCatching { ProcessBuilder("/system/bin/ping","-n","-c","2","-W","1","-i","0.3",HELSINKI)
        .redirectErrorStream(true).start() }.getOrNull() ?: return@withContext null
    try {
        if(!proc.waitFor(3,TimeUnit.SECONDS))return@withContext null
        val out=proc.inputStream.bufferedReader().use{it.readText()}
        Regex("""time[=<]([0-9.]+)\s*ms""").findAll(out).mapNotNull{it.groupValues[1].toDoubleOrNull()}
            .minOrNull()?.let{ kotlin.math.ceil(it).toInt() }
    } finally { proc.destroy() }
}
