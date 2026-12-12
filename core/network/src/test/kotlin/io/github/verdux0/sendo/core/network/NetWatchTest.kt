package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Test

class NetWatchTest {
    private fun ip(text: String) = InetAddress.getByName(text) as Inet4Address

    private val wifi = InterfaceAddress("wlan0", ip("192.168.1.20"))
    private val hotspot = InterfaceAddress("swlan0", ip("192.168.43.1"))

    @Test
    fun sameWhileTheAddressIsStillThere() {
        assertEquals(NetCheck.Same, NetWatch.check(ip("192.168.1.20"), NetMode.SAME_WIFI, listOf(wifi, hotspot)))
        assertEquals(NetCheck.Same, NetWatch.check(ip("192.168.43.1"), NetMode.HOTSPOT_LOCAL, listOf(wifi, hotspot)))
    }

    @Test
    fun wifiWithAnotherAddressIsAMove() {
        val renewed = wifi.copy(address = ip("192.168.1.57"))
        assertEquals(
            NetCheck.Moved(ip("192.168.1.57")),
            NetWatch.check(ip("192.168.1.20"), NetMode.SAME_WIFI, listOf(renewed)),
        )
    }

    @Test
    fun noWifiOrStoppedHotspotIsLost() {
        assertEquals(NetCheck.Lost, NetWatch.check(ip("192.168.1.20"), NetMode.SAME_WIFI, emptyList()))
        assertEquals(NetCheck.Lost, NetWatch.check(ip("192.168.1.20"), NetMode.SAME_WIFI, listOf(hotspot)))
        // El hotspot propio que desaparece no «se mueve» a la Wi-Fi cliente.
        assertEquals(NetCheck.Lost, NetWatch.check(ip("192.168.43.1"), NetMode.HOTSPOT_LOCAL, listOf(wifi)))
    }

    @Test
    fun downInterfacesDoNotCount() {
        val down = wifi.copy(isUp = false)
        assertEquals(NetCheck.Lost, NetWatch.check(ip("192.168.1.20"), NetMode.SAME_WIFI, listOf(down)))
    }
}
