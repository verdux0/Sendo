package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubnetProbeTest {
    private fun ip(text: String) = InetAddress.getByName(text) as Inet4Address

    @Test
    fun asksTheRestOfTheSlash24AndNeverPublicAddresses() {
        val hosts = SubnetProbe.hosts(ip("192.168.1.20"))
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertTrue("192.168.1.20" !in hosts)
        assertTrue(SubnetProbe.hosts(ip("8.8.8.8")).isEmpty())
    }

    @Test
    fun readsTheBeacon() {
        val found = SubnetProbe.parse(
            "192.168.1.34",
            8080,
            "{\"n\":\"Bar \\\"Ana\\\" \\u00f1\",\"p\":\"/s/abcDEF\",\"t\":99}",
        )
        assertEquals(FoundServer("Bar \"Ana\" ñ", "http://192.168.1.34:8080/s/abcDEF", 99), found)
        assertNull(SubnetProbe.parse("192.168.1.34", 8080, "<html>otro servidor</html>"))
        assertNull(SubnetProbe.parse("192.168.1.34", 8080, "{\"p\":\"/admin\"}"))
    }

    @Test
    fun findsServersOldestFirst() = runTest {
        val answers = mapOf(
            "http://192.168.1.50:8080/sendo" to "{\"n\":\"Nuevo\",\"p\":\"/s/nuevo1\",\"t\":200}",
            "http://192.168.1.7:8081/sendo" to "{\"n\":\"Viejo\",\"p\":\"/s/viejo1\",\"t\":100}",
        )
        val probe = SubnetProbe(fetch = { answers[it] })
        val found = probe.find(ip("192.168.1.20"))
        assertEquals(listOf("Viejo", "Nuevo"), found.map { it.name })
        assertEquals("http://192.168.1.7:8081/s/viejo1", found.first().link)
    }

    @Test
    fun firstAsksTheHintsBeforeAnyoneElseAndStops() = runTest {
        val asked = mutableListOf<String>()
        val probe = SubnetProbe(fetch = { url ->
            synchronized(asked) { asked += url }
            if (url == "http://192.168.1.1:8080/sendo") "{\"n\":\"Punto\",\"p\":\"/s/punto1\",\"t\":5}" else null
        })
        val found = probe.first(ip("192.168.1.20"), hints = listOf("192.168.1.1", "10.0.0.1"))
        assertEquals("Punto", found?.name)
        assertEquals("http://192.168.1.1:8080/sendo", asked.first())
        assertTrue("una pista fuera de la red no se pregunta", asked.none { "10.0.0.1" in it })
    }

    @Test
    fun firstIsNullWhenNobodyAnswers() = runTest {
        assertNull(SubnetProbe(fetch = { null }).first(ip("192.168.1.20")))
    }
}
