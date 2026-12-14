package io.github.verdux0.sendo.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkFingerprintTest {
    private val router = "fe80::a2b5:3cff:fe12:3456"

    @Test
    fun theRouterV6AddressIgnoresTheWifiName() {
        // Con o sin permiso para leer el nombre, la misma red da la misma huella.
        val a = NetworkFingerprint.of("Casa", "192.168.1.1", 24, router)
        val b = NetworkFingerprint.of(null, "192.168.1.1", 24, "$router%wlan0")
        assertEquals(a, b)
        assertNotEquals(a, NetworkFingerprint.of("Casa", "192.168.1.1", 24, "fe80::a2b5:3cff:fe12:9999"))
    }

    @Test
    fun withoutItTheNameAndSubnetCount() {
        val home = NetworkFingerprint.of("Casa", "192.168.1.1", 24, null)
        assertEquals(home, NetworkFingerprint.of("Casa", "192.168.1.1", 24, null))
        assertNotEquals(home, NetworkFingerprint.of("Bar", "192.168.1.1", 24, null))
        assertNotEquals(home, NetworkFingerprint.of("Casa", "192.168.0.1", 24, null))
        // Una dirección IPv6 aleatoria (privacidad) no vale como huella del router.
        assertEquals(home, NetworkFingerprint.of("Casa", "192.168.1.1", 24, "fe80::1c4d:9a2e:77b1:2f0c"))
    }

    @Test
    fun noGatewayNoFingerprint() {
        assertNull(NetworkFingerprint.of("Casa", null, 24, router))
    }

    @Test
    fun recognisesHardwareAddresses() {
        assertTrue(NetworkFingerprint.fromHardware(router))
        assertTrue(NetworkFingerprint.fromHardware("fe80::2ff:fe00:1"))
        assertFalse(NetworkFingerprint.fromHardware("fe80::1"))
        assertFalse(NetworkFingerprint.fromHardware("2001:db8::a2b5:3cff:fe12:3456"))
    }
}
