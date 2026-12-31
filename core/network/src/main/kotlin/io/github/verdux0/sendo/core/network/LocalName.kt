package io.github.verdux0.sendo.core.network

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.util.Locale
import kotlin.concurrent.thread

/**
 * La dirección `nombre.local` del servidor (v2, fase 3). Android no deja anunciar un nombre propio
 * con NsdManager (`setHostname` está oculto), así que esto contesta a mano a las preguntas mDNS
 * por ese nombre con la IP del servidor. Es un extra: el QR y el enlace siguen yendo por IP.
 *
 * Solo responde a preguntas tipo A (o ANY) por exactamente `nombre.local`; todo lo demás se ignora.
 */
object MdnsWire {
    const val TYPE_A = 1
    const val TYPE_ANY = 255
    private const val CLASS_IN = 1
    private const val CACHE_FLUSH = 0x8000
    private const val UNICAST_RESPONSE = 0x8000
    const val TTL_SECONDS = 120

    data class Question(val name: String, val type: Int, val unicast: Boolean)

    /** Las preguntas de un paquete mDNS; vacía si es una respuesta o no se entiende. */
    fun questions(packet: ByteArray, length: Int = packet.size): List<Question> = runCatching {
        if (length < HEADER) return emptyList()
        val flags = u16(packet, 2)
        if (flags and QR_BIT != 0) return emptyList()
        val count = u16(packet, 4)
        var pos = HEADER
        List(count) {
            val (name, next) = readName(packet, pos, length)
            pos = next
            if (pos + 4 > length) error("corto")
            val type = u16(packet, pos)
            val klass = u16(packet, pos + 2)
            pos += 4
            Question(name, type, klass and UNICAST_RESPONSE != 0)
        }
    }.getOrDefault(emptyList())

    /** Respuesta con el registro A de [host] (`nombre.local`) → [ip]. */
    fun answer(host: String, ip: Inet4Address, ttl: Int = TTL_SECONDS): ByteArray {
        val out = ByteArrayOutputStream()
        // Cabecera: id 0, respuesta con autoridad, 0 preguntas, 1 respuesta.
        listOf(0, QR_BIT or AA_BIT, 0, 1, 0, 0).forEach { out.u16(it) }
        host.trimEnd('.').split('.').forEach { label ->
            val bytes = label.toByteArray(Charsets.UTF_8)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        out.u16(TYPE_A)
        out.u16(CLASS_IN or CACHE_FLUSH)
        out.u16(ttl ushr 16)
        out.u16(ttl and 0xFFFF)
        out.u16(4)
        out.write(ip.address)
        return out.toByteArray()
    }

    /** `nombre.local` en minúsculas, o null si [label] no vale como etiqueta DNS. */
    fun host(label: String?): String? = label?.lowercase(Locale.ROOT)
        ?.takeIf { LABEL.matches(it) }?.let { "$it.local" }

    private fun readName(p: ByteArray, start: Int, length: Int): Pair<String, Int> {
        val labels = mutableListOf<String>()
        var pos = start
        var end = -1
        var jumps = 0
        while (true) {
            if (pos >= length) error("corto")
            val len = p[pos].toInt() and 0xFF
            when {
                len == 0 -> {
                    pos++
                    break
                }

                len and 0xC0 == 0xC0 -> {
                    // Puntero de compresión.
                    if (pos + 1 >= length || ++jumps > MAX_JUMPS) error("puntero")
                    if (end < 0) end = pos + 2
                    pos = ((len and 0x3F) shl 8) or (p[pos + 1].toInt() and 0xFF)
                }

                else -> {
                    if (pos + 1 + len > length) error("corto")
                    labels += String(p, pos + 1, len, Charsets.UTF_8)
                    pos += 1 + len
                }
            }
        }
        return labels.joinToString(".").lowercase(Locale.ROOT) to (if (end >= 0) end else pos)
    }

    private fun u16(p: ByteArray, at: Int) = ((p[at].toInt() and 0xFF) shl 8) or (p[at + 1].toInt() and 0xFF)

    private fun ByteArrayOutputStream.u16(v: Int) {
        write((v ushr 8) and 0xFF)
        write(v and 0xFF)
    }

    private const val HEADER = 12
    private const val QR_BIT = 0x8000
    private const val AA_BIT = 0x0400
    private const val MAX_JUMPS = 16
    private val LABEL = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
}

/**
 * Contesta en la Wi-Fi a quien pregunte por [host] (`nombre.local`) con [ip]. Al empezar se anuncia
 * dos veces, como manda mDNS. Se cierra con [close]; si el puerto 5353 no se puede compartir con el
 * del sistema, simplemente no contesta (el enlace por IP sigue funcionando).
 */
class LocalNameResponder(private val host: String, private val ip: Inet4Address) : AutoCloseable {
    private val group = InetAddress.getByName(MDNS_GROUP)

    @Volatile
    private var socket: MulticastSocket? = null

    fun start(): Boolean {
        val s = runCatching {
            MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(MDNS_PORT))
                timeToLive = 255
                val iface = NetworkInterface.getByInetAddress(ip)
                if (iface != null) {
                    networkInterface = iface
                    joinGroup(InetSocketAddress(group, MDNS_PORT), iface)
                } else {
                    @Suppress("DEPRECATION")
                    joinGroup(group)
                }
            }
        }.getOrNull() ?: return false
        socket = s
        thread(name = "sendo-local", isDaemon = true) { serve(s) }
        thread(name = "sendo-local-anuncio", isDaemon = true) {
            repeat(2) {
                send(s, MdnsWire.answer(host, ip), group, MDNS_PORT)
                Thread.sleep(ANNOUNCE_GAP_MILLIS)
            }
        }
        return true
    }

    private fun serve(s: MulticastSocket) {
        val buf = ByteArray(MAX_PACKET)
        while (!s.isClosed) {
            val packet = DatagramPacket(buf, buf.size)
            try {
                s.receive(packet)
            } catch (e: java.io.IOException) {
                if (s.isClosed) return
                continue
            }
            if (packet.length == 0) continue
            val wanted = MdnsWire.questions(buf, packet.length).filter {
                it.name == host && (it.type == MdnsWire.TYPE_A || it.type == MdnsWire.TYPE_ANY)
            }
            if (wanted.isEmpty()) continue
            val answer = MdnsWire.answer(host, ip)
            // Pregunta normal: respuesta al grupo. Con el bit «unicast» o desde otro puerto (un
            // resolvedor sencillo), directa a quien pregunta.
            val direct = packet.port != MDNS_PORT || wanted.all { it.unicast }
            if (direct) send(s, answer, packet.address, packet.port) else send(s, answer, group, MDNS_PORT)
        }
    }

    private fun send(s: MulticastSocket, data: ByteArray, to: InetAddress, port: Int) {
        runCatching { s.send(DatagramPacket(data, data.size, to, port)) }
    }

    override fun close() {
        val s = socket ?: return
        socket = null
        // Adiós: TTL 0 para que los demás lo olviden ya.
        send(s, MdnsWire.answer(host, ip, ttl = 0), group, MDNS_PORT)
        runCatching { s.close() }
    }

    private companion object {
        const val MDNS_GROUP = "224.0.0.251"
        const val MDNS_PORT = 5353
        const val MAX_PACKET = 9_000
        const val ANNOUNCE_GAP_MILLIS = 1_000L
    }
}
