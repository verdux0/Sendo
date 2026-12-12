package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HotspotTest {
    private fun ip(s: String) = InetAddress.getByName(s) as Inet4Address

    @Test
    fun cleanSsidRemovesQuotes() {
        assertEquals("AndroidShare_1234", HotspotText.cleanSsid("\"AndroidShare_1234\""))
        assertEquals("Red", HotspotText.cleanSsid("Red"))
        assertEquals("", HotspotText.cleanSsid(null))
        assertEquals("\"", HotspotText.cleanSsid("\""))
    }

    @Test
    fun hotspotIpIgnoresClientWifi() {
        val candidates = listOf(
            InterfaceAddress("wlan0", ip("192.168.1.34")),
            InterfaceAddress("wlan2", ip("10.20.30.1")),
        )
        assertEquals(ip("10.20.30.1"), InterfaceResolver.pickHotspot(candidates))
    }

    @Test
    fun hotspotIpPrefersKnownNames() {
        val candidates = listOf(
            InterfaceAddress("wlan2", ip("10.20.30.1")),
            InterfaceAddress("swlan0", ip("192.168.97.1")),
        )
        assertEquals(ip("192.168.97.1"), InterfaceResolver.pickHotspot(candidates))
    }

    @Test
    fun hotspotIpNullWhenOnlyClientWifiOrCellular() {
        val candidates = listOf(
            InterfaceAddress("wlan0", ip("192.168.1.34")),
            InterfaceAddress("rmnet_data0", ip("10.1.2.3")),
        )
        assertNull(InterfaceResolver.pickHotspot(candidates))
    }
}
