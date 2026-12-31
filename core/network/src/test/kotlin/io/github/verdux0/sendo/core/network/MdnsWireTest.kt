package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MdnsWireTest {
    /** Pregunta mDNS como la manda un móvil: id 0, una pregunta. */
    private fun query(name: String, type: Int, unicast: Boolean = false): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        listOf(0, 0, 1, 0, 0, 0).forEach {
            out.write(it ushr 8)
            out.write(it and 0xFF)
        }
        name.split('.').forEach {
            out.write(it.length)
            out.write(it.toByteArray())
        }
        out.write(0)
        out.write(0)
        out.write(type)
        out.write(if (unicast) 0x80 else 0)
        out.write(1)
        return out.toByteArray()
    }

    @Test
    fun readsTheQuestionCaseInsensitive() {
        val q = MdnsWire.questions(query("Server-1.LOCAL", MdnsWire.TYPE_A, unicast = true)).single()
        assertEquals("server-1.local", q.name)
        assertEquals(MdnsWire.TYPE_A, q.type)
        assertTrue(q.unicast)
    }

    @Test
    fun followsCompressionPointers() {
        // Dos preguntas: la segunda apunta al nombre de la primera.
        val first = query("server-1.local", MdnsWire.TYPE_A)
        first[5] = 2
        val second = byteArrayOf(0xC0.toByte(), 12, 0, MdnsWire.TYPE_ANY.toByte(), 0, 1)
        val qs = MdnsWire.questions(first + second)
        assertEquals(listOf("server-1.local", "server-1.local"), qs.map { it.name })
        assertEquals(MdnsWire.TYPE_ANY, qs[1].type)
    }

    @Test
    fun ignoresAnswersAndBrokenPackets() {
        val answer = MdnsWire.answer("server-1.local", InetAddress.getByName("192.168.1.20") as Inet4Address)
        assertEquals(emptyList<MdnsWire.Question>(), MdnsWire.questions(answer))
        assertEquals(
            emptyList<MdnsWire.Question>(),
            MdnsWire.questions(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 63)),
        )
        // Un puntero que se apunta a sí mismo no cuelga.
        val loop = byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0xC0.toByte(), 12, 0, 1, 0, 1)
        assertEquals(emptyList<MdnsWire.Question>(), MdnsWire.questions(loop))
    }

    @Test
    fun theAnswerCarriesTheAddress() {
        val ip = InetAddress.getByName("192.168.1.20") as Inet4Address
        val a = MdnsWire.answer("server-1.local", ip)
        assertEquals(0x84, a[2].toInt() and 0xFF)
        assertArrayEquals(ip.address, a.copyOfRange(a.size - 4, a.size))
        // Nombre: 8 "server-1" 5 "local" 0.
        assertEquals(8, a[12].toInt())
        assertEquals("server-1", String(a, 13, 8))
    }

    @Test
    fun onlyValidLabelsBecomeHosts() {
        assertEquals("server-1.local", MdnsWire.host("Server-1"))
        assertNull(MdnsWire.host("-mal"))
        assertNull(MdnsWire.host(""))
        assertNull(MdnsWire.host("con espacio"))
    }
}
