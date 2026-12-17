package io.woomi.vpn

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class DirectoryTest {
    private val sample=Base64.getEncoder().encodeToString("aes-256-gcm:sample-pass".toByteArray())
    private val entry="ss://$sample@8.8.8.8:12221"

    @Test fun noLocalAddressesOrPlugins(){
        for(ip in listOf("127.0.0.1","169.254.169.254","10.9.4.3","198.18.1.1","192.168.3.8","172.16.0.11",
                "100.72.6.1","192.0.2.1","localhost","[::1]","1.1.1.257","0177.1.0.1")){
            assertNull(readNode(entry.replace("8.8.8.8",ip)))
        }
        assertNull(readNode(entry+"/?plugin=other"))
        assertNull(readNode(entry.replace("12221","0")))
        assertNull(readNode(entry.replace(sample,"none:12345")))
    }

    @Test fun websocketTLS(){
        val link="vless://00112233-4455-6677-8899-aabbccddeeff@9.9.9.9:443?security=tls&type=ws&host=edge.example.org&path=%2Fa%3Fed%3D5"
        val node=requireNotNull(readNode(link))
        assertEquals("VLESS",node.protocol)
        assertTrue(node.args().endsWith("|edge.example.org|edge.example.org|/a?ed=5"))
        assertEquals(2,decodeFeed(link+"#name\n"+entry).size)
        for(bad in listOf(link+"&allowInsecure=1",link+"&type=ws",link+"&flow=unknown",
            link.replace("9.9.9.9","127.0.0.1"),link.replace("ws","tcp"),
            link.replace("tls","none"),link.replace("edge","bad%0d%0a"),
            link.replace("%2Fa","%2F%2Fbad"),link.replace("00112233","invalid"))){
            assertNull(readNode(bad))
        }
    }

    @Test fun feedFormats(){
        val text=listOf(entry+"#name",entry,entry.replace("8.8.8.8","9.9.9.9")).joinToString("\n")
        for(body in listOf(text,Base64.getEncoder().encodeToString(text.toByteArray()))){
            val nodes=decodeFeed(body)
            assertEquals(2,nodes.size)
            assertEquals("aes-256-gcm",nodes[0].method)
            assertEquals("9.9.9.9",nodes[1].ip)
        }
    }
}
