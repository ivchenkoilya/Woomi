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
        v.saveLocal("local@example.test")
        assertEquals("local@example.test",v.localAddress())
        assertFalse(v.str("local.address").contains("example.test"))
        assertNull(v.identity())
        v.saveLocal("")
        assertTrue(v.localAddress().isEmpty())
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
        assertEquals(tlsKey, unwrapLink("happ://add/"+tlsKey))
        assertEquals("Hysteria 2",parseKey("hy2://test@vpn.example.org:443?sni=vpn.example.org")?.protocol)
        assertNull(parseKey("hy2://test@vpn.example.org:443?insecure=1"))
        assertEquals("Shadowsocks 2022",parseKey("ss://2022-blake3-aes-128-gcm:MDEyMzQ1Njc4OWFiY2RlZg==@vpn.example.org:443")?.protocol)
        val yaml="proxies:\n  - {name: Riga, type: trojan, password: sample, server: vpn.example.org, port: 443}"
        assertEquals("Riga",parseSubscription(yaml,yaml).keys.single().title)
        val json="""{"outbounds":[{"type":"vmess","tag":"Bern","uuid":"00112233-4455-4677-8899-aabbccddeeff","server":"vpn.example.org","server_port":443,"tls":{"enabled":true}}]}"""
        assertEquals("Bern",parseSubscription(json,json).keys.single().title)
        assertEquals(config,wireGuardText("wg://"+java.util.Base64.getEncoder().encodeToString(config.toByteArray())))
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
        v.put("fx",1)
        v.put("welcomed",true)
        v.put("lang","ru")
        v.put("mode", 1)
        v.put("apps", setOf("com.android.shell"))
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
            // A second Android UID has to reach the private listener through the allow-list.
            val shell=ins.uiAutomation.executeShellCommandRw("toybox nc -w 6 10.77.66.1 37911")
            val writer=android.os.ParcelFileDescriptor.AutoCloseOutputStream(shell[1])
            writer.write("WOOMI\n".toByteArray())
            writer.flush()
            val line=android.os.ParcelFileDescriptor.AutoCloseInputStream(shell[0]).bufferedReader().use{it.readLine()}
            writer.close()
            assertEquals("echo WOOMI",line)
            if(args.getString("full")=="yes"){
                ctx.command("stop")
                Thread.sleep(1800)
                v.put("mode",0)
                val internet=config.replace("10.77.66.1/32","0.0.0.0/0")
                    .replace("[Peer]","DNS = 10.77.66.1\n[Peer]")
                v.save(internet,"CI full",id,null)
                v.put("disclosure",true)
                ctx.command("on")
                for(attempt in 1..50){
                    Thread.sleep(1000)
                    if(state.value.phase==Phase.ONLINE)break
                }
                val live=state.value
                val current=requireNotNull(ctx.cm.activeNetwork)
                val link=ctx.cm.getLinkProperties(current)
                println("full phase=${live.phase} rx=${live.rx} tx=${live.tx} reason=${live.reason} dns=${link?.dnsServers} routes=${link?.routes?.size}")
                assertEquals(Phase.ONLINE,live.phase)
                assertTrue(live.rx>0 && live.tx>0 && live.ip.isNotBlank())
                assertTrue(ctx.cm.routeOk(current,setOf(InetAddress.getByName("10.77.66.1"))))
                // The host blocks only the test peer's forwarded traffic, preserving DNS,
                // the VPN interface, local echo and the WireGuard handshake.
                if (args.getString("outage")=="yes") {
                    val marker=File(ctx.filesDir,"test-outage")
                    marker.writeText("block")
                    try {
                        for (attempt in 1..65) {
                            Thread.sleep(1000)
                            if (state.value.phase==Phase.LOST) break
                        }
                        val lost=state.value
                        assertEquals("VPN kept online without internet",Phase.LOST,lost.phase)
                        assertEquals("",lost.ip)
                        assertEquals(current,ctx.cm.activeNetwork)
                    } finally { marker.delete() }
                    for (attempt in 1..40) {
                        Thread.sleep(1000)
                        if (state.value.phase==Phase.ONLINE) break
                    }
                    assertEquals(Phase.ONLINE,state.value.phase)
                    assertEquals(live.since,state.value.since)
                    assertTrue(state.value.rx>live.rx && state.value.tx>live.tx)
                }
                ctx.command("restart")
                Thread.sleep(1200)
                for(attempt in 1..35){
                    Thread.sleep(1000)
                    if(state.value.phase==Phase.ONLINE && state.value.since>live.since)break
                }
                val restarted=state.value
                assertEquals("Restart failed: "+restarted.reason,Phase.ONLINE,restarted.phase)
                assertTrue(restarted.since>live.since)
                assertTrue(restarted.rx>0 && restarted.tx>0 && restarted.ip.isNotBlank())
            }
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
