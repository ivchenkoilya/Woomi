package io.woomi.vpn

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class ImportTest {
    private val sample=Base64.getEncoder().encodeToString("aes-256-gcm:sample-pass".toByteArray())
    private val entry="ss://$sample@8.8.8.8:12221"

    @Test fun noLocalAddressesOrPlugins(){
        for(ip in listOf("127.0.0.1","169.254.169.254","10.9.4.3","198.18.1.1","192.168.3.8","172.16.0.11",
                "100.72.6.1","192.0.2.1","localhost","[::1]","1.1.1.257","0177.1.0.1")){
            assertNull(parseKey(entry.replace("8.8.8.8",ip)))
        }
        assertNull(parseKey(entry+"/?plugin=other"))
        assertNull(parseKey(entry.replace("12221","0")))
        assertNull(parseKey(entry.replace(sample,"none:12345")))
    }

    @Test fun importsOnlySuppliedEndpoints(){
        val text=listOf(entry+"#name",entry,entry.replace("8.8.8.8","9.9.9.9")).joinToString("\n")
        for(body in listOf(text,Base64.getEncoder().encodeToString(text.toByteArray()))){
            val nodes=subscriptionLinks(body).mapNotNull(::parseKey).distinctBy{it.id}
            assertEquals(listOf("8.8.8.8","9.9.9.9"),nodes.map{it.address})
            assertEquals("aes-256-gcm",nodes.first().method)
        }
        assertTrue(subscriptionLinks("").isEmpty())
    }
}
