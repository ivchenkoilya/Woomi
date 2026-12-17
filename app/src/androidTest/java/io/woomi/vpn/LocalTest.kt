package io.woomi.vpn

import android.content.*
import android.net.*
import androidx.test.platform.app.InstrumentationRegistry
import com.wireguard.crypto.KeyPair
import java.io.File
import java.net.*
import org.junit.*
import org.junit.Assert.*

class LocalTest {
    @Test
    fun kernelPeerEcho() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val ctx = ins.targetContext.applicationContext
        val args = InstrumentationRegistry.getArguments()
        val server = args.getString("publicKey")
        Assume.assumeTrue(server != null)
        val pair = KeyPair()
        check(ctx.vault.list().isEmpty())
        val config =
            """
            [Interface]
            PrivateKey = ${pair.privateKey.toBase64()}
            Address = 10.77.66.2/32
            [Peer]
            PublicKey = $server
            Endpoint = 10.0.2.2:49983
            AllowedIPs = 10.77.66.1/32
            PersistentKeepalive = 3
        """
                .trimIndent()
        val v = ctx.vault
        val fakeUrl="https://billing.example.org/r/test-only"
        val tlsKey="vless://00112233-4455-4677-8899-aabbccddeeff@9.9.9.9:443?security=tls&type=ws&host=edge.example.org&path=%2Fa#Paris"
        val realityKey=tlsKey.replace("type=ws","type=tcp&flow=xtls-rprx-vision").replace("security=tls","security=reality&pbk="+"a".repeat(43)).replace("Paris","Oslo")
        val input=java.util.Base64.getEncoder().encodeToString((tlsKey+"\n"+realityKey).toByteArray())
        val result=parseSubscription(fakeUrl,input,"upload=50; download=200; total=1000; expire=1900000000")
        assertEquals(2,result.keys.size)
        assertEquals(750L,result.total-result.used)
        assertEquals("VLESS · REALITY",result.keys[1].protocol)
        assertNull(parseKey(tlsKey.replace("9.9.9.9","127.0.0.1")))
        assertNull(parseKey(tlsKey.replace("security=tls","security=tls&allowInsecure=1")))
        v.saveBook(result)
        v.choose(result,result.keys[1])
        v.saveBook(parseSubscription(fakeUrl,realityKey+"\n"+tlsKey))
        assertEquals("Oslo",v.selected()?.name)
        assertEquals(fakeUrl,v.subscription(result.id).source)
        check(!v.str(result.id).contains("example.org"))
        v.deleteBook(result.id)
        assertTrue(v.set("subs").isEmpty())
        val id = v.save(config, "CI", null, null)
        check(v.config(id).`interface`.keyPair.publicKey == pair.publicKey)
        val file = File(ctx.filesDir, "client.pub")
        file.writeText(pair.publicKey.toBase64())
        Thread.sleep(2500)
        check(VpnService.prepare(ctx) == null) { "No emulator consent" }
        v.put("disclosure", true)
        v.put("fx",0)
        v.put("mode", 1)
        v.put("apps", setOf("com.android.settings"))
        ctx.startActivity(
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        Thread.sleep(2200)
        ctx.command("on")
        try {
            var ok = false
            for (attempt in 0..18) {
                Thread.sleep(1000)
                val n = ctx.cm.activeNetwork ?: continue
                if (
                    ctx.cm
                        .getNetworkCapabilities(n)
                        ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true
                )
                    continue
                ok =
                    runCatching {
                            n.socketFactory.createSocket().use { socket ->
                                socket.connect(InetSocketAddress("10.77.66.1", 37911), 1200)
                                socket.soTimeout = 1500
                                socket.getOutputStream().write("WOOMI\n".toByteArray())
                                socket.getInputStream().bufferedReader().readLine() == "echo WOOMI"
                            }
                        }
                        .getOrDefault(false)
                if (ok) break
            }
            Thread.sleep(1600)
            val s = state.value
            println("phase=${s.phase}, rx=${s.rx}, tx=${s.tx}, reason=${s.reason}")
            assertTrue("No echo. $s", ok)
            assertTrue(s.rx > 0 && s.tx > 0 && s.hs > 0)
            assertEquals(Phase.LIMITED, s.phase)
        } finally {
            ctx.command("stop")
            Thread.sleep(1500)
            file.delete()
            v.delete(id)
        }
        assertEquals(Phase.OFF, state.value.phase)
    }

    // Explicit, isolated smoke test on an empty Android emulator. Only the test
    // app is active. The host runner never routes via the volunteer network.
    @Test fun publicInternet(){
        val ins=InstrumentationRegistry.getInstrumentation()
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("egress")=="yes")
        val ctx=ins.targetContext.applicationContext
        val v=ctx.vault
        check(v.list().isEmpty())
        check(VpnService.prepare(ctx)==null)
        v.put("mode",1)
        v.put("apps",setOf("com.android.settings"))
        v.put("poolConsent",true)
        v.put("selected","pool-auto")
        v.put("fx",0)
        ctx.startActivity(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(2000)
        val results=mutableSetOf<String>()
        val report=File(ctx.filesDir,"egress.txt")
        report.writeText("Beginning availability checks\n")
        for (n in 0..1) {
            if(n==1){
                if(publicServers.value.size<2) break
                val other=publicServers.value.filter{it.ip !in results}
                val picked=other.firstOrNull{it.protocol.startsWith("VLESS")} ?: other.first()
                v.put("selected","pool-${publicServers.value.indexOf(picked)+1}")
            }
            ctx.command("on")
            try{
                var previous=Phase.OFF
                for(attempt in 0..80){
                    Thread.sleep(1000)
                    val s=state.value
                    if(s.phase!=previous){
                        report.appendText("pool=${publicServers.value.size} state=${s.phase} reason=${s.reason} protocol=${s.protocol} in=${s.rx} out=${s.tx} HTTPS=${s.time}\n")
                        previous=s.phase
                    }
                    if(s.phase==Phase.ONLINE){
                        check(s.rx>0 && s.tx>0 && s.time!=null && s.relay.isNotEmpty())
                        results.add(s.relay)
                        break
                    }
                    if(s.phase==Phase.FAILED)break
                }
            }finally{
                ctx.command("stop");Thread.sleep(2300)
                check(state.value.phase==Phase.OFF)
            }
        }
        report.appendText("Distinct confirmed relays = ${results.size}\n")
        assertEquals(report.readText(),2,results.size)
    }
}
