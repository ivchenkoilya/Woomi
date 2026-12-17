package io.woomi.vpn

import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class ModelTest {
    @Test
    fun noFalsePositive() {
        assertFalse(verified(0, 100, 1500, true, true))
        assertFalse(verified(1, 190002, 1500, true, true))
        assertFalse(verified(1, 100, 0, true, true))
        assertFalse(verified(1, 100, 1, false, true))
        assertFalse(verified(1, 100, 1, true, false))
        assertTrue(verified(1, 100, 1, true, true))
    }

    @Test
    fun tuning() {
        assertTrue(validateTuning("", "0"))
        assertTrue(validateTuning("1420", "25"))
        assertFalse(validateTuning("1024", ""))
        assertFalse(validateTuning("", "65536"))
    }

    @Test
    fun counters() {
        assertEquals(0, speed(-2, 1))
        assertEquals(200, speed(400, 2000))
        assertEquals("25:10:01", elapsed(90601))
    }

    @Test
    fun complement() {
        fun ip(s: String) =
            InetAddress.getByName(s).address.fold(0L) { n, b -> (n shl 8) + (b.toInt() and 255) }
        val ranges =
            publicRoutes().map {
                val base = ip(it.substringBefore('/'))
                base until base + (1L shl (32 - it.substringAfter('/').toInt()))
            }
        listOf("10.0.0.1", "172.16.0.0", "172.31.255.255", "192.168.3.2").forEach {
            assertFalse(ranges.any { r -> ip(it) in r })
        }
        listOf("1.1.1.1", "172.15.255.255", "172.32.0.0", "192.169.1.1").forEach {
            assertTrue(ranges.any { r -> ip(it) in r })
        }
    }

    @Test
    fun selection() {
        val p = Profile("a", "A", "example.org", 0, false)
        assertNull(fastest(listOf(p), emptyMap()))
        assertEquals(
            p,
            fastest(listOf(p, p.copy(id = "b", partial = true)), mapOf("a" to 22, "b" to 3)),
        )
    }

    @Test
    fun invalidInput() {
        assertThrows(IllegalArgumentException::class.java) { parseWG("") }
    }
}
