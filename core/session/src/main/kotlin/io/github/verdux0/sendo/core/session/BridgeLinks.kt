package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.chat.ChatHub
import io.github.verdux0.sendo.core.network.BridgeChannel
import io.github.verdux0.sendo.core.network.BridgeQr
import io.github.verdux0.sendo.core.network.BridgeSocket
import io.github.verdux0.sendo.core.network.BridgeTransport
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Estado del puente entre redes (C5-09), para la app. */
sealed interface BridgeState {
    data object Off : BridgeState

    /** Este móvil enseña [qr] y espera a otro anfitrión. [links]: redes unidas ahora. */
    data class Hosting(val qr: String, val links: Int) : BridgeState

    data object Joining : BridgeState

    data class Linked(val links: Int) : BridgeState

    data class Failed(val reason: String) : BridgeState
}

/**
 * Los puentes de una sesión: enseñar un QR y aceptar conexiones, o unirse con el QR de otro.
 * Cada conexión se cifra ([BridgeChannel]) y se engancha al chat ([ChatHub.attachBridge]). Todo
 * se corta al cancelar [scope] (al detener la sesión).
 */
internal class BridgeLinks(
    private val scope: CoroutineScope,
    private val transport: BridgeTransport,
    private val hub: ChatHub,
    private val _state: MutableStateFlow<BridgeState>,
) {
    private val links = AtomicInteger(0)
    private var job: Job? = null
    private var hostQr: BridgeQr? = null

    fun host(): String? {
        if (!transport.supported) return null
        stop()
        val qr = BridgeQr.random()
        hostQr = qr
        _state.value = BridgeState.Hosting(qr.encode(), links.get())
        job = scope.launch {
            try {
                transport.host(qr.id).collect { socket -> launch { link(socket, qr, isHost = true) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = BridgeState.Failed(e.message ?: "Bluetooth")
            }
        }
        return qr.encode()
    }

    /** Se une al puente del QR. Devuelve false si el texto no es un QR de puente. */
    fun join(text: String): Boolean {
        val qr = BridgeQr.parse(text) ?: return false
        stop()
        hostQr = null
        _state.value = BridgeState.Joining
        job = scope.launch {
            val socket = try {
                transport.connect(qr.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = BridgeState.Failed(e.message ?: "No se encontró el puente")
                return@launch
            }
            val linked = link(socket, qr, isHost = false)
            _state.value = BridgeState.Failed(if (linked) "Se cortó el puente" else "Clave distinta o puente caído")
        }
        return true
    }

    fun stop() {
        job?.cancel()
        job = null
        hostQr = null
        _state.value = BridgeState.Off
    }

    /** Engancha [socket] al chat hasta que se corte. False si no llegó a enlazar (clave distinta). */
    private suspend fun link(socket: BridgeSocket, qr: BridgeQr, isHost: Boolean): Boolean {
        val channel = try {
            withContext(Dispatchers.IO) { BridgeChannel.open(socket.input, socket.output, qr, isHost) }
        } catch (e: IOException) {
            socket.close()
            return false
        }
        val outbox = Channel<String>(OUTBOX)
        val bridge = hub.attachBridge(send = { outbox.trySend(it).isSuccess }, close = { socket.close() })
        outbox.trySend(hub.bridgeHello())
        changed(links.incrementAndGet())
        try {
            coroutineScope {
                val writer = launch(Dispatchers.IO) {
                    runCatching { for (message in outbox) channel.write(message) }
                    socket.close()
                }
                val reader = launch(Dispatchers.IO) {
                    runCatching { while (true) bridge.receive(channel.read()) }
                }
                try {
                    reader.join()
                } finally {
                    socket.close()
                    outbox.close()
                    writer.cancel()
                }
            }
        } finally {
            bridge.closed()
            changed(links.decrementAndGet())
        }
        return true
    }

    private fun changed(count: Int) {
        // Tras «Detener» los enlaces que se cierran ya no cambian nada.
        if (_state.value == BridgeState.Off) return
        val qr = hostQr
        _state.value = when {
            qr != null -> BridgeState.Hosting(qr.encode(), count)
            count > 0 -> BridgeState.Linked(count)
            else -> _state.value
        }
    }

    private companion object {
        const val OUTBOX = 256
    }
}
