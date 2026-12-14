package io.github.verdux0.sendo.core.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.jvm.javaio.toInputStream
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Rutas de las referencias (v2), solo para la app de quien comparte; `o` es su id:
 * - `POST /ref/{token}?sala=&o=&nick=&ip=&port=`: comparte archivos (una línea por archivo,
 *   `id\ttamaño\ttipo\tnombre`). Si vuelven los mismos ids, los grises vuelven a estar disponibles.
 *   Con `ip` y `port` se prueba el modo directo; responde `{"direct":true|false}`.
 * - `GET /ref/{token}/wait?o=`: espera larga; devuelve las órdenes (`open` o `push`) en JSON.
 * - `POST /ref/{token}/ok/{ticket}?o=`: el enlace directo de un solo uso ya vale.
 * - `POST /ref/{token}/push/{ticket}?o=`: el archivo pedido, que se pasa a quien descarga.
 * - `POST /ref/{token}/thumb?o=&f=`: miniatura JPEG de un archivo.
 * - `POST /ref/{token}/bye?o=`: se va; sus archivos se quedan en gris.
 */
internal fun Routing.referenceRoutes(context: TransferContext) {
    val refs = context.references
    post("/ref/{token}") {
        call.findShare(context) ?: return@post
        val library = call.roomLibrary(context) ?: return@post
        if (!library.uploadsAllowed.value) return@post call.refuse(UploadRejection.DISABLED)
        val id = call.request.queryParameters["o"]?.takeIf { References.ID.matches(it) }
        val nick = Uploads.sanitizeNick(call.request.queryParameters["nick"])
        val body = withContext(Dispatchers.IO) {
            call.receiveChannel().toInputStream().use { readText(it, REGISTER_BODY_MAX) }
        }
        val files = body?.let(::parseFiles)
        if (id == null || nick == null || files == null) return@post call.refuse(UploadRejection.BAD_REQUEST)
        val sharer = refs.sharer(id, nick)
        sharer.seen()
        sharer.direct = call.directAddress()
        val known = library.items.value.mapNotNull { item ->
            (item.file as? RemoteFile)?.takeIf { it.sharer === sharer }?.fileId
        }.toSet()
        // v2: quien comparte desde la app entra en el chat con el mismo nickname.
        val owner = context.extras.passNamed(nick)?.let { Owner.Visitor(it.nick, it.id) } ?: Owner.Visitor(nick)
        files.filter { it.fileId !in known }.forEach { f ->
            library.add(RemoteFile(f.name, f.size, f.mime, sharer, f.fileId), owner)
        }
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondText("{\"direct\":${sharer.direct != null}}", ContentType.Application.Json)
    }
    get("/ref/{token}/wait") {
        call.findShare(context) ?: return@get
        val sharer = call.sharer(refs) ?: return@get
        val commands = sharer.nextCommands()
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondText(commands.joinToString(",", "[", "]"), ContentType.Application.Json)
    }
    post("/ref/{token}/ok/{ticket}") {
        call.findShare(context) ?: return@post
        val sharer = call.sharer(refs) ?: return@post
        call.respond(
            if (sharer.opened(
                    call.parameters["ticket"].orEmpty(),
                )
            ) {
                HttpStatusCode.NoContent
            } else {
                HttpStatusCode.NotFound
            },
        )
    }
    post("/ref/{token}/push/{ticket}") {
        call.findShare(context) ?: return@post
        val sharer = call.sharer(refs) ?: return@post
        val body = call.receiveChannel().toInputStream()
        val delivered = sharer.deliver(call.parameters["ticket"].orEmpty(), body)
        call.respond(if (delivered) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
    }
    post("/ref/{token}/thumb") {
        call.findShare(context) ?: return@post
        val sharer = call.sharer(refs) ?: return@post
        val fileId = call.request.queryParameters["f"]?.takeIf { References.ID.matches(it) }
        val jpeg = withContext(Dispatchers.IO) {
            call.receiveChannel().toInputStream().use { readBytes(it, THUMB_MAX) }
        }
        if (fileId == null || jpeg == null) return@post call.respond(HttpStatusCode.BadRequest)
        sharer.setThumbnail(fileId, jpeg)
        call.respond(HttpStatusCode.NoContent)
    }
    post("/ref/{token}/bye") {
        call.findShare(context) ?: return@post
        call.sharer(refs)?.leave() ?: return@post
        call.respond(HttpStatusCode.NoContent)
    }
}

/** Un archivo de la lista que manda la app al compartir. */
internal data class SharedRef(val fileId: String, val size: Long?, val mime: String, val name: String)

/** `id\ttamaño\ttipo\tnombre` por línea; null si alguna línea no vale o son demasiadas. */
internal fun parseFiles(body: String): List<SharedRef>? {
    val lines = body.lines().filter { it.isNotBlank() }
    if (lines.isEmpty() || lines.size > MAX_FILES) return null
    return lines.map { line ->
        val parts = line.split('\t', limit = 4)
        if (parts.size != 4) return null
        val id = parts[0].takeIf { References.ID.matches(it) } ?: return null
        val size = if (parts[1].isEmpty()) null else parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val mime = parts[2].takeIf { it.length in 3..MIME_MAX && '/' in it } ?: "application/octet-stream"
        val name = Uploads.sanitizeFileName(parts[3]) ?: return null
        SharedRef(id, size, mime, name)
    }
}

/**
 * El servidor pequeño de quien comparte, si responde. Solo se acepta su propia IP (la de la
 * petición, nunca otra) y solo si de verdad contesta: si la Wi-Fi aísla a los clientes, no llega y
 * todo va a través de este servidor.
 */
private suspend fun ApplicationCall.directAddress(): DirectAddress? {
    val ip = request.queryParameters["ip"] ?: return null
    val port = request.queryParameters["port"]?.toIntOrNull()?.takeIf { it in 1..65_535 } ?: return null
    if (ip != request.local.remoteAddress) return null
    val address = DirectAddress(ip, port)
    return address.takeIf { withContext(Dispatchers.IO) { answers(it) } }
}

private fun answers(address: DirectAddress): Boolean = runCatching {
    val conn = URI("http://${address.ip}:${address.port}/r/ping").toURL().openConnection() as HttpURLConnection
    conn.connectTimeout = PING_MILLIS
    conn.readTimeout = PING_MILLIS
    conn.useCaches = false
    try {
        conn.responseCode == HttpURLConnection.HTTP_OK && conn.inputStream.use { readText(it, 64) } == DIRECT_PING
    } finally {
        conn.disconnect()
    }
}.getOrDefault(false)

private suspend fun ApplicationCall.sharer(refs: References): Sharer? {
    val sharer = refs.find(request.queryParameters["o"])
    // Desconocido (p. ej. tras un relevo): su app vuelve a compartir.
    if (sharer == null) respond(HttpStatusCode.NotFound)
    return sharer
}

private suspend fun ApplicationCall.refuse(rejection: UploadRejection) {
    respondText(rejection.message, ContentType.Text.Plain, HttpStatusCode.fromValue(rejection.status))
}

private fun readBytes(input: java.io.InputStream, max: Int): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8_192)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
        if (out.size() > max) return null
    }
    return out.toByteArray()
}

private fun readText(input: java.io.InputStream, max: Int): String? = readBytes(input, max)?.toString(Charsets.UTF_8)

/** Lo que contesta `/r/ping` el servidor pequeño de quien comparte. */
const val DIRECT_PING = "sendo"

private const val REGISTER_BODY_MAX = 256 * 1024
private const val THUMB_MAX = 256 * 1024
private const val MAX_FILES = 500
private const val MIME_MAX = 127
private const val PING_MILLIS = 1_500
