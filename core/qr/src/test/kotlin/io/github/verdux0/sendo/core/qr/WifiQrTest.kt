package io.github.verdux0.sendo.core.qr

import org.junit.Assert.assertEquals
import org.junit.Test

class WifiQrTest {
    @Test
    fun encodesWpaNetwork() {
        assertEquals("WIFI:T:WPA;S:Sendo-4F2A;P:k8v2q7mx;;", WifiQr.encode("Sendo-4F2A", "k8v2q7mx"))
    }

    @Test
    fun escapesSpecialCharacters() {
        val expected = """WIFI:T:WPA;S:a\;b\,c;P:x\:y\"z\\;;"""
        assertEquals(expected, WifiQr.encode("a;b,c", """x:y"z\"""))
    }

    @Test
    fun openNetworkHasNoPassword() {
        assertEquals("WIFI:T:nopass;S:Casa;;", WifiQr.encode("Casa", null))
    }

    @Test
    fun hiddenFlag() {
        assertEquals("WIFI:T:WPA;S:X;P:12345678;H:true;;", WifiQr.encode("X", "12345678", hidden = true))
    }
}
