package io.github.verdux0.sendo.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryRulesTest {
    @Test
    fun acceptsOnlyPrivateAddressesAndSendoPaths() {
        assertEquals("http://192.168.1.5:8080/s/abcDEF_1", DiscoveryRules.link("192.168.1.5", 8080, "/s/abcDEF_1"))
        assertEquals("http://10.2.0.1:41000/s/tok-en", DiscoveryRules.link("10.2.0.1", 41000, "/s/tok-en"))
        assertNull(DiscoveryRules.link("8.8.8.8", 8080, "/s/abcdef"))
        assertNull(DiscoveryRules.link("192.168.1.5", 8080, "/admin"))
        assertNull(DiscoveryRules.link("192.168.1.5", 0, "/s/abcdef"))
        assertNull(DiscoveryRules.link("example.com", 8080, "/s/abcdef"))
        assertNull(DiscoveryRules.link("192.168.01.5", 8080, "/s/abcdef"))
        assertNull(DiscoveryRules.link("192.168.1.5", 8080, null))
    }

    @Test
    fun namesAreCleanAndShort() {
        assertEquals("Casa de Leo", DiscoveryRules.name("  Casa de Leo\n"))
        assertEquals("a b", DiscoveryRules.name("a‮b"))
        assertEquals("Sendo", DiscoveryRules.name("  "))
        assertEquals(32, DiscoveryRules.name("x".repeat(50)).length)
    }

    @Test
    fun recognisesOnlySendoServerLinks() {
        assertTrue(DiscoveryRules.isServerLink("http://192.168.1.34:8080/s/abcDEF_1"))
        assertTrue(DiscoveryRules.isServerLink("http://10.0.0.7:8081/s/abcdef#nick=eva&sala=ayuda"))
        assertFalse(DiscoveryRules.isServerLink("http://8.8.8.8:8080/s/abcdef"))
        assertFalse(DiscoveryRules.isServerLink("https://192.168.1.34:8080/s/abcdef"))
        assertFalse(DiscoveryRules.isServerLink("http://192.168.1.34:8080/admin"))
        assertFalse(DiscoveryRules.isServerLink("http://192.168.1.34:8080/s/abcdef?x=1"))
        assertFalse(DiscoveryRules.isServerLink("http://ejemplo.com:8080/s/abcdef"))
        assertFalse(DiscoveryRules.isServerLink("javascript:alert(1)"))
    }

    @Test
    fun oneRuleReadsEverySendoLink() {
        val plain = DiscoveryRules.serverLink("http://192.168.1.34:8081/s/abcDEF_1")!!
        assertEquals(ServerLink("192.168.1.34", 8081, "abcDEF_1"), plain)
        assertEquals("http://192.168.1.34:8081", plain.origin)
        // Lo que acepta el QR: galería, barra final, consulta, fragmento y sin puerto (el 80).
        assertEquals(true, DiscoveryRules.serverLink("http://10.0.0.7:8080/g/abcdef/")?.gallery)
        assertEquals("abcdef", DiscoveryRules.serverLink("http://10.0.0.7:8080/s/abcdef?x=1#pase=k")?.token)
        assertEquals(80, DiscoveryRules.serverLink("http://192.168.43.1/s/abcdef")?.port)
        assertEquals("abcdef", DiscoveryRules.serverLink("http://10.0.0.7:8080/s/abcdef/ayuda/salas")?.token)
        listOf(
            "http://8.8.8.8:8080/s/abcdef",
            "https://192.168.1.34:8080/s/abcdef",
            "http://192.168.1.34:8080/admin",
            "http://192.168.1.300:8080/s/abcdef",
            "http://192.168.1.34:0/s/abcdef",
            "http://192.168.1.34:8080/s/abc",
            "http://ejemplo.com/s/abcdef",
        ).forEach { assertNull(it, DiscoveryRules.serverLink(it)) }
    }
}
