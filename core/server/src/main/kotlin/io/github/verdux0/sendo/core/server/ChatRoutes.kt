package io.github.verdux0.sendo.core.server

import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch

/**
 * `WS /ws/{token}` (C5-03): pasa el texto entre el navegador y el [ChatGateway]. Cada conexión
 * tiene una cola de salida limitada: si alguien no lee, se le cierra en vez de llenar la memoria.
 * No se anota la dirección de nadie.
 */
fun Application.chatModule(context: TransferContext) {
    val chat = context.extras.chat ?: return
    install(WebSockets) {
        pingPeriodMillis = PING_MILLIS
        timeoutMillis = TIMEOUT_MILLIS
        maxFrameSize = MAX_FRAME_BYTES
        masking = false
    }
    routing {
        webSocket("/ws/{token}") {
            if (context.registry.lookup(call.parameters["token"]) !is ShareRegistry.Lookup.Found) {
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Enlace no válido"))
                return@webSocket
            }
            // Solo la propia página del servidor (o un cliente sin navegador, que no manda Origin).
            val origin = call.request.headers[HttpHeaders.Origin]
            if (origin != null && !LocalOrigin.isSame(origin, call.request.headers[HttpHeaders.Host])) {
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Origen no permitido"))
                return@webSocket
            }
            val queue = Channel<String>(QUEUE_SIZE)
            val connection = chat.open(
                send = { queue.trySend(it).isSuccess },
                close = { queue.close() },
            )
            val writer = launch {
                queue.consumeEach { outgoing.send(Frame.Text(it)) }
                close(CloseReason(CloseReason.Codes.NORMAL, ""))
            }
            try {
                for (frame in incoming) {
                    if (frame is Frame.Text) connection.receive(frame.readText())
                }
            } finally {
                connection.closed()
                queue.close()
                writer.cancel()
            }
        }
    }
}

private const val PING_MILLIS = 10_000L
private const val TIMEOUT_MILLIS = 20_000L
private const val MAX_FRAME_BYTES = 16L * 1024
private const val QUEUE_SIZE = 256
