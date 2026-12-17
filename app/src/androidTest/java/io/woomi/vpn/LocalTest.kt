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
        val id = v.save(config, "CI", null, null)
        check(v.config(id).`interface`.keyPair.publicKey == pair.publicKey)
        val file = File(ctx.filesDir, "client.pub")
        file.writeText(pair.publicKey.toBase64())
        Thread.sleep(2500)
        check(VpnService.prepare(ctx) == null) { "No emulator consent" }
        v.put("disclosure", true)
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
}
