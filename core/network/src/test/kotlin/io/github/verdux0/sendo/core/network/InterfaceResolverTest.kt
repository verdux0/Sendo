package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InterfaceResolverTest {
    private fun ip(s: String) = InetAddress.getByName(s) as Inet4Address

    @Test
    fun prefersHotspotInterfaceOverWifi() {
        val candidates = listOf(
            InterfaceAddress("wlan0", ip("192.168.1.34")),
            InterfaceAddress("swlan0", ip("10.43.118.1")),
        )
        assertEquals(ip("10.43.118.1"), InterfaceResolver.pickForMode(candidates, NetMode.HOTSPOT_LOCAL))
    }

    @Test
    fun sameWifiUsesWlan0() {
        val candidates = listOf(
            InterfaceAddress("rmnet_data0", ip("10.120.4.7")),
            InterfaceAddress("wlan0", ip("192.168.1.34")),
        )
        assertEquals(ip("192.168.1.34"), InterfaceResolver.pickForMode(candidates, NetMode.SAME_WIFI))
    }

    @Test
    fun skipsLoopbackDownPublicAndCellular() {
        val candidates = listOf(
            InterfaceAddress("lo", ip("127.0.0.1"), isLoopback = true),
            InterfaceAddress("wlan0", ip("192.168.1.34"), isUp = false),
            InterfaceAddress("eth9", ip("8.8.8.8")),
            InterfaceAddress("rmnet0", ip("10.0.0.5")),
        )
        assertNull(InterfaceResolver.pickForMode(candidates, NetMode.SAME_WIFI))
    }

    @Test
    fun fallsBackToUnknownPrivateInterface() {
        val candidates = listOf(InterfaceAddress("vendor_ap7", ip("172.20.3.1")))
        assertEquals(ip("172.20.3.1"), InterfaceResolver.pickForMode(candidates, NetMode.HOTSPOT_LOCAL))
    }

    @Test
    fun privateRanges() {
        assertTrue(InterfaceResolver.isPrivate(ip("10.1.2.3")))
        assertTrue(InterfaceResolver.isPrivate(ip("172.16.0.1")))
        assertTrue(InterfaceResolver.isPrivate(ip("172.31.255.1")))
        assertTrue(InterfaceResolver.isPrivate(ip("192.168.43.1")))
        assertFalse(InterfaceResolver.isPrivate(ip("172.32.0.1")))
        assertFalse(InterfaceResolver.isPrivate(ip("100.64.0.1")))
    }
}
