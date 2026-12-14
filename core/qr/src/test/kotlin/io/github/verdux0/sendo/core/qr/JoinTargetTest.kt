package io.github.verdux0.sendo.core.qr

import org.junit.Assert.assertEquals
import org.junit.Test

class JoinTargetTest {
    @Test
    fun acceptsSendoLinksOnTheLocalNetworkAndDropsTheFragment() {
        assertEquals(
            JoinTarget.Link("http://192.168.1.20:8080/s/abcDEF123"),
            JoinTarget.parse(" http://192.168.1.20:8080/s/abcDEF123#pase=x "),
        )
        assertEquals(
            JoinTarget.Link("http://10.0.0.5:8080/g/tok_en-1?sala=fotos"),
            JoinTarget.parse("http://10.0.0.5:8080/g/tok_en-1?sala=fotos"),
        )
    }

    @Test
    fun keepsTheRoomAndInviteOfARoomQr() {
        assertEquals(
            JoinTarget.Link("http://10.0.0.5:8080/s/token1", "música", "Abc_def-123"),
            JoinTarget.parse("http://10.0.0.5:8080/s/token1#sala=m%C3%BAsica&inv=Abc_def-123"),
        )
        // Basura en el fragmento se ignora, pero el enlace vale.
        assertEquals(
            JoinTarget.Link("http://10.0.0.5:8080/s/token1"),
            JoinTarget.parse("http://10.0.0.5:8080/s/token1#sala=%3Cb%3E&inv=x"),
        )
    }

    @Test
    fun refusesInternetHttpsAndOtherPaths() {
        listOf(
            "https://192.168.1.20:8080/s/abcdef",
            "http://example.com/s/abcdef",
            "http://8.8.8.8/s/abcdef",
            "http://192.168.1.20:8080/admin",
            "http://172.32.0.1/s/abcdef",
            "http://192.168.001.2/s/abcdef",
            "javascript:alert(1)",
            "hola",
        ).forEach { assertEquals(it, JoinTarget.Unknown, JoinTarget.parse(it)) }
    }

    @Test
    fun recognisesTheWifiQrAndItsEscapedName() {
        assertEquals(JoinTarget.Wifi("Sendo-AB;C", "x"), JoinTarget.parse("WIFI:T:WPA;S:Sendo-AB\\;C;P:x;;"))
        assertEquals(
            JoinTarget.Wifi("Fiesta", "k7mq2xpf9tbn4hwr"),
            JoinTarget.parse(WifiQr.encode("Fiesta", "k7mq2xpf9tbn4hwr")),
        )
    }

    @Test
    fun readsPasswordAndSecurityInAnyOrder() {
        assertEquals(
            JoinTarget.Wifi("Bar", "a:b;c\\d", JoinTarget.WifiSecurity.WPA3),
            JoinTarget.parse("WIFI:P:a\\:b\\;c\\\\d;S:Bar;T:SAE;;"),
        )
        assertEquals(
            JoinTarget.Wifi("Libre", null, JoinTarget.WifiSecurity.OPEN),
            JoinTarget.parse(WifiQr.encode("Libre", null)),
        )
        assertEquals(JoinTarget.Unknown, JoinTarget.parse("WIFI:T:WPA;P:x;;"))
    }

    @Test
    fun readsBackAQrItDrew() {
        val link = "http://192.168.50.10:8080/s/Zx9-token"
        val qr = QrMatrix.encode(link)
        val scale = 6
        val side = qr.size * scale
        val pixels = IntArray(side * side) { i ->
            val x = (i % side) / scale
            val y = (i / side) / scale
            if (qr.isDark(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        assertEquals(link, QrReader.decode(side, side, pixels))
        assertEquals(null, QrReader.decode(side, side, IntArray(side * side) { 0xFFFFFFFF.toInt() }))
    }
}
