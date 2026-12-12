package io.github.verdux0.sendo.core.network

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * QR del puente (C5-09): `SENDO-PUENTE:1:<id>:<clave>`. El id dice qué anuncio Bluetooth buscar;
 * la clave (256 bits al azar, nueva cada vez) cifra todo lo que cruza. Quien no ha visto el QR
 * no puede leer ni meter mensajes.
 */
data class BridgeQr(val id: String, val key: ByteArray) {
    fun encode(): String = "$PREFIX$VERSION:$id:" + Base64.getUrlEncoder().withoutPadding().encodeToString(key)

    override fun equals(other: Any?): Boolean = other is BridgeQr && other.id == id && other.key.contentEquals(key)

    override fun hashCode(): Int = id.hashCode() * 31 + key.contentHashCode()

    companion object {
        const val PREFIX = "SENDO-PUENTE:"
        private const val VERSION = 1
        const val KEY_BYTES = 32
        const val ID_BYTES = 4
        private val ID = Regex("^[0-9a-f]{8}$")

        fun random(rnd: SecureRandom = SecureRandom()): BridgeQr {
            val id = ByteArray(ID_BYTES).also(rnd::nextBytes).joinToString("") { "%02x".format(it) }
            return BridgeQr(id, ByteArray(KEY_BYTES).also(rnd::nextBytes))
        }

        fun parse(text: String): BridgeQr? {
            val parts = text.trim().removePrefix(PREFIX).split(':')
            if (!text.trim().startsWith(PREFIX) || parts.size != 3 || parts[0] != VERSION.toString()) return null
            val id = parts[1].takeIf { ID.matches(it) } ?: return null
            val key = runCatching { Base64.getUrlDecoder().decode(parts[2]) }.getOrNull() ?: return null
            return if (key.size == KEY_BYTES) BridgeQr(id, key) else null
        }
    }
}

/**
 * Canal cifrado sobre un flujo de bytes (L2CAP o cualquier otro). Cada lado manda 16 bytes al
 * azar; la clave de la sesión sale de la del QR y de los dos azares (HMAC-SHA256), así nunca se
 * repite un nonce aunque se use el mismo QR otra vez. AES-256-GCM con contador por sentido: un
 * mensaje cambiado, repetido o de otro sentido se rechaza y el canal se cierra.
 */
class BridgeChannel private constructor(
    private val input: DataInputStream,
    private val output: DataOutputStream,
    key: ByteArray,
    private val isHost: Boolean,
) {
    private val aes = SecretKeySpec(key, "AES")
    private var sent = 0L
    private var received = 0L

    /** Cifra y manda un mensaje. No es seguro llamarlo desde dos hilos a la vez. */
    @Throws(IOException::class)
    fun write(text: String) {
        val plain = text.toByteArray(Charsets.UTF_8)
        require(plain.size <= MAX_PLAIN) { "Mensaje demasiado grande" }
        val nonce = nonce(if (isHost) HOST_TO_CLIENT else CLIENT_TO_HOST, ++sent)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, aes, GCMParameterSpec(TAG_BITS, nonce))
        val sealed = cipher.doFinal(plain)
        output.writeInt(NONCE_BYTES + sealed.size)
        output.write(nonce)
        output.write(sealed)
        output.flush()
    }

    /** Lee y descifra el siguiente mensaje; lanza IOException si algo no cuadra. */
    @Throws(IOException::class)
    fun read(): String {
        val length = input.readInt()
        if (length !in NONCE_BYTES + TAG_BYTES..NONCE_BYTES + TAG_BYTES + MAX_PLAIN) throw IOException("Trama inválida")
        val frame = ByteArray(length).also(input::readFully)
        val nonce = frame.copyOfRange(0, NONCE_BYTES)
        val buffer = ByteBuffer.wrap(nonce)
        val direction = buffer.int
        val counter = buffer.long
        if (direction != (if (isHost) CLIENT_TO_HOST else HOST_TO_CLIENT)) throw IOException("Sentido equivocado")
        if (counter <= received) throw IOException("Mensaje repetido")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(TAG_BITS, nonce))
        val plain = try {
            cipher.doFinal(frame, NONCE_BYTES, frame.size - NONCE_BYTES)
        } catch (e: AEADBadTagException) {
            throw IOException("Clave distinta o mensaje alterado", e)
        }
        received = counter
        return String(plain, Charsets.UTF_8)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private const val NONCE_BYTES = 12
        private const val SALT_BYTES = 16
        const val MAX_PLAIN = 16 * 1024
        private const val HOST_TO_CLIENT = 0x53454e44 // «SEND»
        private const val CLIENT_TO_HOST = 0x4f505545 // «OPUE»
        private val LABEL = "sendo-puente-1".toByteArray(Charsets.US_ASCII)
        private const val PROOF = "sendo-puente-ok"

        /** Intercambia los azares y deja el canal listo. [isHost]: quien enseñó el QR. */
        @Throws(IOException::class)
        fun open(
            input: InputStream,
            output: OutputStream,
            qr: BridgeQr,
            isHost: Boolean,
            rnd: SecureRandom = SecureRandom(),
        ): BridgeChannel {
            val din = DataInputStream(input)
            val dout = DataOutputStream(output)
            val mine = ByteArray(SALT_BYTES).also(rnd::nextBytes)
            dout.write(mine)
            dout.flush()
            val theirs = ByteArray(SALT_BYTES).also(din::readFully)
            val (hostSalt, clientSalt) = if (isHost) mine to theirs else theirs to mine
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(qr.key, "HmacSHA256"))
            mac.update(LABEL)
            mac.update(hostSalt)
            mac.update(clientSalt)
            val channel = BridgeChannel(din, dout, mac.doFinal(), isHost)
            // Prueba de clave: si el otro no tiene la del QR, se corta aquí, antes de enlazar nada.
            channel.write(PROOF)
            if (channel.read() != PROOF) throw IOException("Clave distinta")
            return channel
        }

        private fun nonce(direction: Int, counter: Long): ByteArray =
            ByteBuffer.allocate(NONCE_BYTES).putInt(direction).putLong(counter).array()
    }
}
