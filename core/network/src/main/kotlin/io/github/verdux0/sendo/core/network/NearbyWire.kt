package io.github.verdux0.sendo.core.network

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer

/**
 * Servidores cercanos (v2, fase 5a). Cada servidor en marcha emite por Bluetooth LE una baliza
 * corta: su id, el canal L2CAP donde contesta y si admite visitantes. Quien la ve se conecta a
 * ese canal y recibe los detalles ([NearbyInfo]).
 */
data class NearbyBeacon(val id: String, val psm: Int, val visitors: Boolean)

/**
 * Lo que un servidor cuenta de sí a quien está cerca. [wifiQr] (el texto `WIFI:…` para entrar en
 * su red) solo va si admite visitantes; [ssid] va siempre, para poder decir a qué Wi-Fi conectarse.
 */
data class NearbyInfo(val name: String, val people: Int, val visitors: Boolean, val ssid: String?, val wifiQr: String?)

object NearbyWire {
    const val BEACON_BYTES = 7
    private const val VERSION = 1
    private const val MAX_TEXT = 512
    private val ID = Regex("^[0-9a-f]{8}$")

    /** id (4 bytes), PSM (2 bytes) y banderas (1 byte: visitantes). */
    fun beacon(b: NearbyBeacon): ByteArray = ByteBuffer.allocate(BEACON_BYTES)
        .putInt(b.id.toLong(16).toInt())
        .putShort(b.psm.toShort())
        .put(if (b.visitors) 1 else 0)
        .array()

    fun beacon(data: ByteArray?): NearbyBeacon? {
        if (data == null || data.size != BEACON_BYTES) return null
        val buf = ByteBuffer.wrap(data)
        val id = "%08x".format(buf.int)
        val psm = buf.short.toInt() and 0xFFFF
        val flags = buf.get().toInt()
        if (!ID.matches(id) || psm == 0) return null
        return NearbyBeacon(id, psm, flags and 1 != 0)
    }

    fun info(i: NearbyInfo): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { d ->
            d.writeByte(VERSION)
            d.writeUTF(i.name.take(MAX_TEXT))
            d.writeInt(i.people.coerceAtLeast(0))
            d.writeBoolean(i.visitors)
            d.writeUTF(i.ssid.orEmpty().take(MAX_TEXT))
            d.writeUTF(if (i.visitors) i.wifiQr.orEmpty().take(MAX_TEXT) else "")
        }
        return out.toByteArray()
    }

    fun info(data: ByteArray): NearbyInfo? = runCatching {
        DataInputStream(ByteArrayInputStream(data)).use { d ->
            if (d.readUnsignedByte() != VERSION) return null
            val name = d.readUTF().take(MAX_TEXT)
            val people = d.readInt().coerceAtLeast(0)
            val visitors = d.readBoolean()
            val ssid = d.readUTF().ifEmpty { null }
            val qr = d.readUTF().ifEmpty { null }?.takeIf { visitors }
            NearbyInfo(name, people, visitors, ssid, qr)
        }
    }.getOrNull()
}
