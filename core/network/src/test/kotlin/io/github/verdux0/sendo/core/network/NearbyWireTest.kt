package io.github.verdux0.sendo.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NearbyWireTest {
    @Test
    fun theBeaconFitsAndComesBack() {
        val b = NearbyBeacon("a1b2c3d4", 0x00C5, visitors = true)
        val bytes = NearbyWire.beacon(b)
        assertEquals(NearbyWire.BEACON_BYTES, bytes.size)
        assertEquals(b, NearbyWire.beacon(bytes))
        assertEquals(false, NearbyWire.beacon(NearbyWire.beacon(b.copy(visitors = false)))!!.visitors)
    }

    @Test
    fun strangeBeaconsAreIgnored() {
        assertNull(NearbyWire.beacon(null))
        assertNull(NearbyWire.beacon(ByteArray(6)))
        assertNull(NearbyWire.beacon(NearbyWire.beacon(NearbyBeacon("00000001", 0, true))))
    }

    @Test
    fun theWifiOnlyTravelsWithVisitorsAllowed() {
        val open = NearbyInfo("Fiesta", 3, visitors = true, ssid = "Casa", wifiQr = "WIFI:S:Casa;T:WPA;P:x;;")
        assertEquals(open, NearbyWire.info(NearbyWire.info(open)))
        val closed = NearbyWire.info(NearbyWire.info(open.copy(visitors = false)))!!
        assertNull(closed.wifiQr)
        assertEquals("Casa", closed.ssid)
        assertNull(NearbyWire.info(byteArrayOf(9, 0)))
    }
}
