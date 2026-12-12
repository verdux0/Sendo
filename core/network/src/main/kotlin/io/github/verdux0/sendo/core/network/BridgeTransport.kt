package io.github.verdux0.sendo.core.network

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Una conexión del puente, ya abierta: dos flujos de bytes. */
class BridgeSocket(val input: InputStream, val output: OutputStream, private val onClose: () -> Unit) : Closeable {
    override fun close() {
        runCatching { onClose() }
    }
}

/**
 * Por dónde viaja el puente entre dos redes (C5-09). En el móvil, Bluetooth LE con canales L2CAP
 * ([BleBridgeTransport]); en las pruebas, sockets locales. Lo que viaja ya va cifrado con la clave
 * del QR ([BridgeChannel]); el transporte no la conoce.
 */
interface BridgeTransport {
    /** Si este móvil puede hacer de puente. */
    val supported: Boolean

    /** Anuncia [id] y entrega cada conexión que llega, hasta que se cancele. */
    fun host(id: String): Flow<BridgeSocket>

    /** Busca el anuncio [id] y se conecta; IOException si no lo encuentra a tiempo. */
    @Throws(IOException::class)
    suspend fun connect(id: String): BridgeSocket

    object None : BridgeTransport {
        override val supported = false

        override fun host(id: String): Flow<BridgeSocket> = emptyFlow()

        override suspend fun connect(id: String): BridgeSocket = throw IOException("Sin puente en este móvil")
    }
}
