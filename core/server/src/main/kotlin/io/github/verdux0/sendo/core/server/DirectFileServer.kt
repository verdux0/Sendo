package io.github.verdux0.sendo.core.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * El servidor pequeño de un móvil que comparte por referencia (v2, modo directo): quien descarga
 * viene aquí desde el servidor de la red con un enlace de un solo archivo (`/r/{ticket}`). Escucha
 * solo en la IP de la red local y solo sirve los enlaces que ha abierto el servidor de la red; cada
 * uno vale [TICKET_MILLIS] para poder reanudar la descarga con rangos.
 */
class DirectFileServer(
    private val clock: () -> Long = System::currentTimeMillis,
    private val firstPort: Int = FIRST_PORT,
) {
    private data class Ticket(val file: ServedFile, val until: Long)

    private val tickets = ConcurrentHashMap<String, Ticket>()
    private var server: EmbeddedServer<*, *>? = null

    /** Arranca en [host] y devuelve el puerto. */
    suspend fun start(host: Inet4Address): Int {
        val port = withContext(Dispatchers.IO) {
            KtorTransferServer.freePort(
                host,
                (
                    firstPort until
                        firstPort + PORT_ATTEMPTS
                    ).toList(),
            )
        }
        val engine = embeddedServer(CIO, host = host.hostAddress, port = port) {
            install(PartialContent)
            routing {
                get("/r/ping") { call.respondText(DIRECT_PING, ContentType.Text.Plain) }
                get("/r/{ticket}") {
                    val ticket = tickets[call.parameters["ticket"]]?.takeIf { it.until > clock() }
                    if (ticket == null) {
                        call.respond(HttpStatusCode.NotFound)
                        return@get
                    }
                    call.response.header(HttpHeaders.CacheControl, "no-store")
                    val inline = call.request.queryParameters["inline"] == "1"
                    call.respond(ServedFileContent(ticket.file, null, inline))
                }
            }
        }
        withContext(Dispatchers.Default) { engine.startSuspend(wait = false) }
        server = engine
        return port
    }

    /** El servidor de la red pide un enlace para [file]. */
    fun allow(ticket: String, file: ServedFile) {
        val now = clock()
        tickets.entries.removeIf { it.value.until <= now }
        tickets[ticket] = Ticket(file, now + TICKET_MILLIS)
    }

    suspend fun stop() {
        val engine = server ?: return
        server = null
        tickets.clear()
        withContext(Dispatchers.Default) { engine.stopSuspend(gracePeriodMillis = 200, timeoutMillis = 1_000) }
    }

    companion object {
        const val FIRST_PORT = 8090
        private const val PORT_ATTEMPTS = 20
        const val TICKET_MILLIS = 30 * 60_000L
    }
}
