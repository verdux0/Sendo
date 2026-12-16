package io.github.verdux0.sendo.core.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.request.contentLength
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.jvm.javaio.toInputStream
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lo que las rutas necesitan saber de la sesión; se puede sustituir en pruebas. */
class TransferContext(
    val registry: ShareRegistry,
    val library: SharedLibrary,
    private val freeBytes: (File) -> Long = { it.usableSpace },
    val extras: ServerExtras = ServerExtras(),
    val thumbnails: Thumbnails = Thumbnails(),
    /** Archivos de otros móviles compartidos por referencia (v2). */
    val references: References = References(),
    /** Los puertos donde puede estar un servidor Sendo: la página los usa para buscar al heredero. */
    val ports: List<Int> = emptyList(),
    private val onEvent: (ServerEvent) -> Unit,
) {
    /** Biblioteca de una sala (`?sala=`); sin sala, la principal. */
    fun libraryFor(room: String?): SharedLibrary? = if (room.isNullOrEmpty()) library else extras.roomLibrary(room)

    private val progress = ConcurrentHashMap<String, TransferProgress>()

    fun progressFor(item: LibraryItem): TransferProgress = progress.getOrPut(item.id) {
        TransferProgress(
            total = item.file.size,
            onProgress = { sent, total -> onEvent(ServerEvent.Progress(item.id, sent, total)) },
            onCompleted = { onEvent(ServerEvent.Completed(item.id)) },
        )
    }

    fun freeSpace(dir: File): Long = freeBytes(dir)

    fun peerOpened() = onEvent(ServerEvent.PeerOpened)

    fun zipCompleted() = onEvent(ServerEvent.ZipCompleted)

    fun uploaded(item: LibraryItem) = onEvent(ServerEvent.Uploaded(item.id))

    fun expired() = onEvent(ServerEvent.Expired)
}

/**
 * Rutas de la sesión:
 * - `GET /s/{token}`: entrada (URL del QR del enlace): chat y salas si hay chat; si no, la galería.
 * - `GET /g/{token}?sala=…`: galería de una sala (B4-03, C5-01).
 * - `WS /ws/{token}`: chat (C5-03), en [chatModule].
 * - `GET /ayuda/{token}/{pagina}`: páginas de ayuda de #ayuda (C5-16).
 * - `POST /relevo/{token}`: sucesores del relevo (R7-12).
 * - `GET /qr/{token}?sala=&inv=`: QR de una sala (C5-08). `GET /api/servidores/{token}`: directorio (C5-18).
 * - `GET /sendo`: baliza sin token para que otra app Sendo de la red lo encuentre sin mDNS (R7-06).
 * - `GET /speed/{token}/down` y `POST /speed/{token}/up`: prueba de velocidad (C5-17).
 * Todas las rutas de archivos aceptan `?sala=` para la biblioteca de una sala.
 * - `GET /api/files/{token}`: lista de la biblioteca en JSON (B4-02).
 * - `GET /d/{token}/{id}`: un archivo, con rangos HTTP; `?inline=1` para verlo en la página, sin contar.
 * - `GET /t/{token}/{id}`: miniatura JPEG de una foto o un vídeo (v2); 404 si no tiene.
 * - `GET /zip/{token}`: todo en un ZIP al vuelo (B4-04).
 * - `POST /u/{token}?name=…&nick=…`: subida de un visitante, si el dueño lo permite (B4-05).
 * - `/ref/{token}/…`: archivos de otros móviles por referencia (v2), en [referenceRoutes].
 * Todo lo demás responde 404; un enlace caducado, 410.
 */
fun Application.transferModule(context: TransferContext) {
    install(PartialContent)
    chatModule(context)
    routing {
        referenceRoutes(context)
        get("/sendo") {
            val b = context.extras.beacon()
            if (b == null) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            // Lleva el enlace: la página de otro servidor de la red lo lee para mudarse tras un relevo
            // (R7-12), pero una web de internet abierta en el mismo móvil no debe poder leerlo.
            val origin = call.request.headers[HttpHeaders.Origin]
            if (LocalOrigin.isLocal(origin)) {
                call.response.header(HttpHeaders.AccessControlAllowOrigin, origin!!)
            }
            call.response.header(HttpHeaders.Vary, HttpHeaders.Origin)
            val json = "{\"n\":\"" + ReceptorPage.json(b.name) + "\",\"p\":\"" + ReceptorPage.json(b.path) +
                "\",\"t\":" + b.since + "}"
            call.respondText(json, ContentType.Application.Json)
        }
        get("/s/{token}") {
            val share = call.findShare(context) ?: return@get
            context.peerOpened()
            call.response.header(HttpHeaders.CacheControl, "no-store")
            val page = if (context.extras.chat !=
                null
            ) {
                ChatPages.app(share, context.ports)
            } else {
                ReceptorPage.render(share)
            }
            call.respondText(page, ContentType.Text.Html.withCharset(Charsets.UTF_8))
        }
        get("/g/{token}") {
            val share = call.findShare(context) ?: return@get
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(ReceptorPage.render(share), ContentType.Text.Html.withCharset(Charsets.UTF_8))
        }
        // Koloboks de Aiwan (v2): GIF fijos del APK. Solo nombres sencillos de una de sus colecciones,
        // así no se puede pedir otro recurso. No cambian: el navegador los guarda.
        get("/k/{token}/{set}/{name}") {
            call.findShare(context) ?: return@get
            val gif = Koloboks.gif(call.parameters["set"], call.parameters["name"])
            if (gif == null) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, "public, max-age=31536000, immutable")
            call.respondBytes(gif, ContentType.Image.GIF)
        }
        get("/ayuda/{token}/{page}") {
            val share = call.findShare(context) ?: return@get
            val page = ChatPages.help(share, call.parameters["page"], context.extras.joinInfo())
            if (page == null) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(page, ContentType.Text.Html.withCharset(Charsets.UTF_8))
        }
        // QR de una sala (C5-08): lleva al enlace de este servidor con la sala y, si es privada, la
        // invitación en el fragmento. Con ?descargar=1 se baja como archivo.
        get("/qr/{token}") {
            call.findShare(context) ?: return@get
            val room = call.request.queryParameters["sala"]?.takeIf { ROOM_PARAM.matches(it) }
            val code = call.request.queryParameters["inv"]?.takeIf { CODE_PARAM.matches(it) }
            val link = context.extras.joinInfo()?.link
            val svg = if (room == null || link == null) {
                null
            } else {
                val fragment = "#sala=" + URLEncoder.encode(room, "UTF-8") + (code?.let { "&inv=$it" } ?: "")
                context.extras.qrSvg(link + fragment)
            }
            if (svg == null) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            if (call.request.queryParameters["descargar"] == "1") {
                call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"sendo-sala.svg\"")
            }
            call.respondText(svg, ContentType.Image.SVG)
        }
        // Directorio de la red (C5-18): los demás servidores y dónde está la #ayuda.
        get("/api/servidores/{token}") {
            call.findShare(context) ?: return@get
            val dir = context.extras.directory()
            val json = buildString {
                append("{\"peers\":[")
                dir.peers.forEachIndexed { i, p ->
                    if (i > 0) append(',')
                    append("{\"name\":\"").append(ReceptorPage.json(p.name))
                    append("\",\"link\":\"").append(ReceptorPage.json(p.link)).append("\"}")
                }
                append("],\"help\":")
                if (dir.helpAt ==
                    null
                ) {
                    append("null")
                } else {
                    append('"').append(ReceptorPage.json(dir.helpAt)).append('"')
                }
                append('}')
            }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(json, ContentType.Application.Json)
        }
        get("/speed/{token}/down") {
            call.findShare(context) ?: return@get
            val bytes = SpeedTest.bytes(call.request.queryParameters["mb"])
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondOutputStream(ContentType.Application.OctetStream, contentLength = bytes) {
                SpeedTest.write(this, bytes)
            }
        }
        post("/speed/{token}/up") {
            call.findShare(context) ?: return@post
            val received = withContext(Dispatchers.IO) {
                call.receiveChannel().toInputStream().use { SpeedTest.drain(it) }
            }
            call.respondText("{\"bytes\":$received}", ContentType.Application.Json)
        }
        get("/api/files/{token}") {
            call.findShare(context) ?: return@get
            val library = call.roomLibrary(context) ?: return@get
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(ReceptorPage.filesJson(library, context.extras.hostPass()), ContentType.Application.Json)
        }
        get("/d/{token}/{id}") {
            call.findShare(context) ?: return@get
            val library = call.roomLibrary(context) ?: return@get
            val item = library.find(call.parameters["id"])
            if (item == null) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            val inline = call.request.queryParameters["inline"] == "1"
            val remote = item.file as? RemoteFile
            if (remote != null) {
                // Por referencia (v2): si su dueño se fue, no está; si puede, directo a su móvil.
                if (!remote.sharer.present) {
                    call.respondText(
                        remote.sharer.nick + " se ha ido",
                        ContentType.Text.Plain.withCharset(Charsets.UTF_8),
                        HttpStatusCode.Conflict,
                    )
                    return@get
                }
                val direct = if (call.request.queryParameters["via"] == "servidor") {
                    null
                } else {
                    remote.sharer.openDirect(remote.fileId, inline)
                }
                if (direct != null) {
                    call.response.header(HttpHeaders.CacheControl, "no-store")
                    call.response.header(HttpHeaders.Location, direct)
                    call.respond(HttpStatusCode.Found)
                    return@get
                }
                call.respond(ServedFileContent(item.file, null, inline))
                return@get
            }
            call.respond(ServedFileContent(item.file, if (inline) null else context.progressFor(item), inline))
        }
        get("/t/{token}/{id}") {
            call.findShare(context) ?: return@get
            val library = call.roomLibrary(context) ?: return@get
            val bytes = library.find(call.parameters["id"])?.let { item ->
                val remote = item.file as? RemoteFile
                if (remote != null) remote.sharer.thumbnail(remote.fileId) else context.thumbnails.of(item)
            }
            if (bytes == null) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            // El archivo de un id no cambia: el navegador puede guardarla un rato.
            call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
            call.respondBytes(bytes, ContentType.Image.JPEG)
        }
        get("/zip/{token}") {
            call.findShare(context) ?: return@get
            val library = call.roomLibrary(context) ?: return@get
            // Lo de quien se ha ido no está disponible (v2).
            val items = library.items.value.filter { (it.file as? RemoteFile)?.sharer?.present != false }
            if (items.isEmpty()) {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.ContentDisposition, ReceptorPage.contentDisposition(ZIP_NAME))
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondOutputStream(ContentType.Application.Zip) {
                ZipWriter.write(items, this)
                context.zipCompleted()
            }
        }
        // Relevo (R7-12): otra app Sendo de la red se apunta como sucesora y recibe la copia del chat.
        post("/relevo/{token}") {
            call.findShare(context) ?: return@post
            val body = withContext(Dispatchers.IO) {
                call.receiveChannel().toInputStream().use { readCappedText(it, RELAY_BODY_MAX) }
            }
            val answer = body?.let { context.extras.relay(it, call.request.local.remoteAddress) }
            if (answer == null) {
                call.respond(HttpStatusCode.NotFound)
                return@post
            }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(answer, ContentType.Application.Json)
        }
        post("/u/{token}") {
            call.findShare(context) ?: return@post
            val library = call.roomLibrary(context) ?: return@post
            call.receiveUpload(context, library)
        }
    }
}

private const val ZIP_NAME = "sendo.zip"

/** Cabecera con la clave del pase del chat en las subidas desde la galería y desde la app (v2). */
internal const val PASS_HEADER = "X-Sendo-Pase"

/**
 * El autor de lo que llega con la cabecera del pase: la única regla de autoría de visitantes
 * (subidas y referencias). Null si no hay cabecera o el pase no existe.
 */
internal fun ApplicationCall.passOwner(context: TransferContext): Owner.Visitor? =
    request.headers[PASS_HEADER]?.takeIf { it.length in 4..128 }
        ?.let { context.extras.passOf(it) }
        ?.let { Owner.Visitor(it.nick, it.id) }
private const val RELAY_BODY_MAX = 2_048

/** La biblioteca de `?sala=`, o 404 si esa sala no existe. */
internal suspend fun ApplicationCall.roomLibrary(context: TransferContext): SharedLibrary? {
    val library = context.libraryFor(request.queryParameters["sala"])
    if (library == null) respond(HttpStatusCode.NotFound)
    return library
}

private suspend fun ApplicationCall.receiveUpload(context: TransferContext, library: SharedLibrary) {
    val policy = library.uploadPolicy
    if (policy == null || !library.uploadsAllowed.value) return reject(UploadRejection.DISABLED)
    val name = Uploads.sanitizeFileName(request.queryParameters["name"])
    val nick = Uploads.sanitizeNick(request.queryParameters["nick"])
    if (name == null || nick == null) return reject(UploadRejection.BAD_REQUEST)

    val used = library.uploadedBytes()
    val free = withContext(Dispatchers.IO) {
        policy.dir.mkdirs()
        context.freeSpace(policy.dir)
    }
    Uploads.check(policy, request.contentLength(), used, free)?.let { return reject(it) }
    val allowance = Uploads.allowance(policy, used, free)

    val target = withContext(Dispatchers.IO) { Uploads.createTarget(policy.dir, name) }
    try {
        val channel = receiveChannel()
        withContext(Dispatchers.IO) { channel.toInputStream().use { Uploads.copyLimited(it, target, allowance) } }
    } catch (e: UploadTooLargeException) {
        return reject(UploadRejection.TOO_LARGE)
    }
    // Si el dueño apagó las subidas mientras llegaba el archivo, no se publica.
    if (!library.uploadsAllowed.value) {
        withContext(Dispatchers.IO) { target.delete() }
        return reject(UploadRejection.DISABLED)
    }
    val mime = Uploads.mimeFor(target.name, request.headers[HttpHeaders.ContentType])
    // v2: con el pase del chat (cabecera de la galería), la subida es de esa persona aunque el
    // nickname escrito sea otro.
    val owner = passOwner(context) ?: Owner.Visitor(nick)
    val item = library.add(UploadedFile(target, target.name, mime), owner)
    context.uploaded(item)
    respondText(ReceptorPage.itemJson(item), ContentType.Application.Json, HttpStatusCode.Created)
}

internal suspend fun ApplicationCall.findShare(context: TransferContext): Share? =
    when (val found = context.registry.lookup(parameters["token"])) {
        is ShareRegistry.Lookup.Found -> found.share

        ShareRegistry.Lookup.Expired -> {
            context.expired()
            respondText(
                ReceptorPage.expiredPage,
                ContentType.Text.Html.withCharset(Charsets.UTF_8),
                HttpStatusCode.Gone,
            )
            null
        }

        ShareRegistry.Lookup.Unknown -> {
            respond(HttpStatusCode.NotFound)
            null
        }
    }

private val ROOM_PARAM = Regex("^[\\p{Ll}\\p{Lo}\\p{N}_-]{2,24}$")
private val CODE_PARAM = Regex("^[A-Za-z0-9_-]{8,64}$")
