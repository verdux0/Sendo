package io.github.verdux0.sendo.core.server

import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

/**
 * Servidor Ktor CIO que escucha solo en la IP de la red local, en el primero libre de [ports]. Son
 * los mismos puertos en los que lo buscan los demás (`SendoBeacon.PORTS`, que pasa la app): por eso
 * no tiene una lista propia.
 */
class KtorTransferServer(private val ports: List<Int>, private val clock: () -> Long = System::currentTimeMillis) :
    TransferServer {

    /**
     * Ojo: no arrancar Ktor dentro de `Dispatchers.IO`. `start()` y `startSuspend()` se quedan
     * esperando para siempre en ese dispatcher (era el atasco en «Preparando…» de la v0.1.0).
     * Se usa `startSuspend` desde el contexto de quien llama y solo la comprobación del puerto va a IO.
     */
    override suspend fun start(
        host: Inet4Address,
        library: SharedLibrary,
        ttlMillis: Long?,
        extras: ServerExtras,
        token: String?,
    ): ServerHandle {
        val events = MutableSharedFlow<ServerEvent>(
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        val registry = ShareRegistry(ttlMillis, clock)
        val share = registry.create(token)
        val context = TransferContext(registry, library, extras = extras, ports = ports) { events.tryEmit(it) }
        val port = withContext(Dispatchers.IO) { freePort(host, ports) }
        val server = embeddedServer(CIO, host = host.hostAddress, port = port) {
            transferModule(context)
        }
        withContext(Dispatchers.Default) { server.startSuspend(wait = false) }

        return ServerHandle(
            linkUrl = "http://${host.hostAddress}:$port/s/${share.token}",
            token = share.token,
            events = events.asSharedFlow(),
            stop = {
                try {
                    withContext(Dispatchers.Default) {
                        server.stopSuspend(gracePeriodMillis = 200, timeoutMillis = 1_000)
                    }
                } finally {
                    registry.clear()
                }
            },
        )
    }

    companion object {
        /** El primero de [ports] libre en [host]. */
        fun freePort(host: Inet4Address, ports: List<Int>): Int {
            for (port in ports) {
                try {
                    ServerSocket().use { it.bind(InetSocketAddress(host, port)) }
                    return port
                } catch (_: IOException) {
                    // ocupado: probar el siguiente
                }
            }
            throw IOException("No hay puerto libre en $ports")
        }
    }
}
