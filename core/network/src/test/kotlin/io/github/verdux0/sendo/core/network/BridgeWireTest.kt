package io.github.verdux0.sendo.core.network

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BridgeWireTest {
    @Test
    fun qrRoundTripsAndRejectsJunk() {
        val qr = BridgeQr.random()
        assertEquals(qr, BridgeQr.parse(qr.encode()))
        assertTrue(qr.encode().startsWith("SENDO-PUENTE:1:"))
        assertNull(BridgeQr.parse("SENDO-PUENTE:2:abcdef12:xx"))
        assertNull(BridgeQr.parse("SENDO-PUENTE:1:ZZZ:AAAA"))
        assertNull(BridgeQr.parse("http://192.168.1.2/s/x"))
    }

    /** Dos extremos unidos por un socket local, como lo haría un canal L2CAP. */
    private fun pair(
        hostQr: BridgeQr,
        clientQr: BridgeQr,
        spy: ByteArrayOutputStream? = null,
    ): Pair<BridgeChannel, BridgeChannel> {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        var host: BridgeChannel? = null
        val t = thread {
            val s = server.accept()
            val out = if (spy == null) s.getOutputStream() else Tee(s.getOutputStream(), spy)
            host = BridgeChannel.open(s.getInputStream(), out, hostQr, isHost = true)
        }
        val c = Socket(InetAddress.getLoopbackAddress(), server.localPort)
        val client = BridgeChannel.open(c.getInputStream(), c.getOutputStream(), clientQr, isHost = false)
        t.join()
        server.close()
        return host!! to client
    }

    private class Tee(val a: OutputStream, val b: OutputStream) : OutputStream() {
        override fun write(x: Int) {
            a.write(x)
            b.write(x)
        }

        override fun write(x: ByteArray, off: Int, len: Int) {
            a.write(x, off, len)
            b.write(x, off, len)
        }

        override fun flush() = a.flush()
    }

    @Test
    fun messagesCrossBothWaysEncrypted() {
        val qr = BridgeQr.random()
        val (host, client) = pair(qr, qr)
        host.write("{\"t\":\"bhello\",\"server\":\"Fiesta\"}")
        assertEquals("{\"t\":\"bhello\",\"server\":\"Fiesta\"}", client.read())
        client.write("ñandú 🎉")
        assertEquals("ñandú 🎉", host.read())
    }

    @Test
    fun aDifferentKeyIsRejectedDuringTheHandshake() {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val t = thread {
            server.accept().use { s ->
                runCatching {
                    BridgeChannel.open(s.getInputStream(), s.getOutputStream(), BridgeQr.random(), isHost = true)
                }
            }
        }
        Socket(InetAddress.getLoopbackAddress(), server.localPort).use { c ->
            try {
                BridgeChannel.open(c.getInputStream(), c.getOutputStream(), BridgeQr.random(), isHost = false)
                fail("Debía rechazarse")
            } catch (e: IOException) {
                assertTrue(e.message!!.contains("Clave"))
            }
        }
        t.join()
        server.close()
    }

    @Test
    fun theWireDoesNotCarryThePlainText() {
        val qr = BridgeQr.random()
        val sniffed = ByteArrayOutputStream()
        val (host, client) = pair(qr, qr, sniffed)
        host.write("mensaje secreto de la fiesta")
        assertEquals("mensaje secreto de la fiesta", client.read())
        assertFalse(String(sniffed.toByteArray(), Charsets.ISO_8859_1).contains("secreto"))
    }
}
