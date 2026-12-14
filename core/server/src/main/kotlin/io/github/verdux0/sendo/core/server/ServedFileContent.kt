package io.github.verdux0.sendo.core.server

import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.jvm.javaio.toByteReadChannel
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * Cuenta los bytes entregados (tarea S3-03). [sent] es el byte más lejano enviado por
 * cualquier petición; [onCompleted] salta la primera vez que una respuesta llega al final.
 */
class TransferProgress(
    private val total: Long?,
    private val onProgress: (sent: Long, total: Long?) -> Unit,
    private val onCompleted: () -> Unit,
) {
    private val furthest = AtomicLong(0)
    private val lastReported = AtomicLong(-1)

    @Volatile
    var completed: Boolean = false
        private set

    val sent: Long get() = furthest.get()

    internal fun reached(position: Long) {
        val now = furthest.updateAndGet { maxOf(it, position) }
        val last = lastReported.get()
        if (now - last >= REPORT_STEP || (total != null && now >= total)) {
            if (lastReported.compareAndSet(last, now)) onProgress(now, total)
        }
    }

    internal fun finished() {
        if (!completed) {
            completed = true
            onCompleted()
        }
    }

    companion object {
        /** Informar cada 256 KB para no inundar la interfaz. */
        const val REPORT_STEP = 256L * 1024
    }
}

/**
 * Respuesta HTTP que lee el archivo desde su origen sin copiarlo (tarea S3-02).
 * El plugin PartialContent de Ktor usa [readFrom] con rango para las descargas reanudables.
 * Sin [progress] (miniaturas de la galería) no cuenta como descarga.
 */
class ServedFileContent(
    private val file: ServedFile,
    private val progress: TransferProgress?,
    inline: Boolean = false,
) : OutgoingContent.ReadChannelContent() {
    override val contentLength: Long? get() = file.size

    override val contentType: ContentType =
        runCatching { ContentType.parse(file.mime) }.getOrDefault(ContentType.Application.OctetStream)

    override val headers: Headers = Headers.build {
        append(
            HttpHeaders.ContentDisposition,
            ReceptorPage.contentDisposition(file.name, inline && showable(file.mime)),
        )
        // Que el navegador no adivine el tipo: un «.jpg» con HTML dentro no se ejecuta.
        append(NOSNIFF_HEADER, "nosniff")
    }

    override fun readFrom(): ByteReadChannel = open(0, file.size)

    override fun readFrom(range: LongRange): ByteReadChannel = open(range.first, range.last - range.first + 1)

    private fun open(start: Long, length: Long?): ByteReadChannel {
        val stream = CountingStream(file.openAt(start), start, length, file.size, progress)
        return stream.toByteReadChannel()
    }
}

internal const val NOSNIFF_HEADER = "X-Content-Type-Options"

/**
 * Lo que se puede abrir dentro de la página (`?inline=1`): imagen, vídeo o audio. El tipo lo
 * declara quien sube o comparte, así que HTML, SVG o cualquier otro van siempre como descarga;
 * si no, su código se ejecutaría en el origen del servidor, con el pase de quien lo abre.
 */
internal fun showable(mime: String): Boolean {
    val type = mime.substringBefore(';').trim().lowercase()
    if (type == "image/svg+xml") return false
    return type.startsWith("image/") || type.startsWith("video/") || type.startsWith("audio/")
}

/** Limita la lectura a [length] bytes e informa de la posición alcanzada. */
private class CountingStream(
    input: InputStream,
    start: Long,
    private val length: Long?,
    private val total: Long?,
    private val progress: TransferProgress?,
) : FilterInputStream(input) {
    private var position = start
    private var remaining = length ?: Long.MAX_VALUE

    override fun read(): Int {
        if (remaining <= 0) return -1
        val b = super.read()
        if (b >= 0) advance(1) else end()
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (remaining <= 0) return -1
        val n = super.read(b, off, minOf(len.toLong(), remaining).toInt())
        if (n > 0) {
            advance(n.toLong())
        } else if (n < 0) {
            end()
        }
        return n
    }

    private fun advance(n: Long) {
        position += n
        remaining -= n
        progress?.reached(position)
        if (total != null && position >= total) progress?.finished()
    }

    private fun end() {
        // Origen sin tamaño conocido: el final del flujo es el final del archivo.
        if (total == null && length == null) progress?.finished()
    }
}
