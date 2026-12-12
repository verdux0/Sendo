package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SameWifiSourceTest {
    private fun ip(s: String) = InetAddress.getByName(s) as Inet4Address

    @Test
    fun usesWifiWhenConnected() = runBlocking {
        val net = SameWifiSource {
            listOf(InterfaceAddress("rmnet0", ip("10.1.1.1")), InterfaceAddress("wlan0", ip("192.168.1.20")))
        }.acquire()
        assertEquals(NetMode.SAME_WIFI, net.mode)
        assertEquals(ip("192.168.1.20"), net.ipv4)
        assertNull(net.ssid)
    }

    @Test
    fun usesSystemHotspotWhenNoWifi() = runBlocking {
        val net = SameWifiSource { listOf(InterfaceAddress("swlan0", ip("10.23.5.1"))) }.acquire()
        assertEquals(NetMode.TETHERING, net.mode)
        assertEquals(ip("10.23.5.1"), net.ipv4)
    }

    @Test(expected = NetError.NoNetwork::class)
    fun failsWithoutLocalNetwork() {
        runBlocking { SameWifiSource { listOf(InterfaceAddress("rmnet0", ip("10.1.1.1"))) }.acquire() }
    }
}
