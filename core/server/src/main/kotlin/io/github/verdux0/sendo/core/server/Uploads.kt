package io.github.verdux0.sendo.core.server

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLConnection

/** Archivo subido por un visitante, guardado en la carpeta privada de la app. */
class UploadedFile(val file: File, override val name: String, override val mime: String) : ServedFile {
    override val size: Long get() = file.length()

    override fun openAt(offset: Long): InputStream {
        val stream = FileInputStream(file)
        if (offset > 0) stream.channel.position(offset)
        return stream
    }
}

/** Por qué se rechaza una subida, con el código HTTP que le corresponde. */
enum class UploadRejection(val status: Int, val message: String) {
    DISABLED(403, "Quien comparte no permite subir archivos."),
    TOO_LARGE(413, "El archivo es demasiado grande."),
    NO_SPACE(507, "No queda espacio en el móvil que comparte."),
    BAD_REQUEST(400, "Falta el nombre del archivo o tu nickname."),
}

class UploadTooLargeException : IOException("Subida demasiado grande")

/** Reglas puras de las subidas: nombres, nicknames y límites (B4-05, B4-06). */
object Uploads {
    const val MAX_NAME = 120
    const val MAX_NICK = 24

    /**
     * Deja solo el nombre (sin rutas), sin caracteres de control ni separadores, y no vacío.
     * Nunca empieza por punto, para que no quede oculto.
     */
    fun sanitizeFileName(raw: String?): String? {
        val base = raw?.substringAfterLast('/')?.substringAfterLast('\\') ?: return null
        val cleaned = base
            .filter { it.code >= 0x20 && it.code != 0x7F && it !in FORBIDDEN }
            .trim()
            .trimStart('.')
            .trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.length <= MAX_NAME) return cleaned
        val ext = cleaned.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 10 }
        return if (ext == null) {
            cleaned.take(MAX_NAME)
        } else {
            cleaned.take(MAX_NAME - ext.length - 1).trimEnd() + "." + ext
        }
    }

    /** Nickname visible: sin control, espacios normalizados, hasta [MAX_NICK] caracteres. */
    fun sanitizeNick(raw: String?): String? {
        val cleaned = raw
            ?.filter { it.code >= 0x20 && it.code != 0x7F }
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(MAX_NICK)
            ?.trim()
        return cleaned?.takeIf { it.isNotEmpty() }
    }

    /** Crea en [dir] un archivo vacío con nombre libre: «foto.jpg», «foto (2).jpg»… */
    @Synchronized
    fun createTarget(dir: File, name: String): File {
        dir.mkdirs()
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var candidate = File(dir, name)
        var n = 2
        while (!candidate.createNewFile()) {
            candidate = File(dir, "$stem ($n)$ext")
            n++
        }
        return candidate
    }

    /**
     * Bytes que aún se pueden aceptar en una subida: lo menor entre el máximo por archivo,
     * lo que queda del total de la sesión y el espacio libre por encima del mínimo.
     */
    fun allowance(policy: UploadPolicy, usedBytes: Long, freeBytes: Long): Long = minOf(
        policy.maxFileBytes,
        policy.maxTotalBytes - usedBytes,
        freeBytes - policy.minFreeBytes,
    ).coerceAtLeast(0)

    /** Decide antes de leer el cuerpo, con el tamaño que anuncia el navegador. */
    fun check(policy: UploadPolicy, declaredLength: Long?, usedBytes: Long, freeBytes: Long): UploadRejection? {
        val length = declaredLength ?: 0
        return when {
            length > policy.maxFileBytes -> UploadRejection.TOO_LARGE
            length > policy.maxTotalBytes - usedBytes -> UploadRejection.NO_SPACE
            length > freeBytes - policy.minFreeBytes -> UploadRejection.NO_SPACE
            else -> null
        }
    }

    /** Copia [input] a [target] sin pasar de [maxBytes]; si se pasa, borra el archivo y lanza. */
    fun copyLimited(input: InputStream, target: File, maxBytes: Long): Long {
        var written = 0L
        try {
            target.outputStream().use { out ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    written += n
                    if (written > maxBytes) throw UploadTooLargeException()
                    out.write(buffer, 0, n)
                }
            }
        } catch (e: IOException) {
            target.delete()
            throw e
        }
        return written
    }

    /** Tipo MIME: el del navegador si es concreto; si no, por la extensión. */
    fun mimeFor(name: String, declared: String?): String {
        val clean = declared?.substringBefore(';')?.trim()?.lowercase()
        if (!clean.isNullOrEmpty() && clean != "application/octet-stream" && '/' in clean) return clean
        return URLConnection.guessContentTypeFromName(name) ?: "application/octet-stream"
    }

    private val FORBIDDEN = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
    private const val BUFFER = 64 * 1024
}

/** Tipo de archivo para los filtros de la galería (B4-03). */
enum class MediaKind(val id: String) {
    PHOTO("foto"),
    VIDEO("video"),
    AUDIO("audio"),
    DOCUMENT("documento"),
    OTHER("otro"),
    ;

    companion object {
        private val DOCUMENT_EXT = setOf(
            "pdf", "doc", "docx", "odt", "rtf", "txt", "md", "xls", "xlsx", "ods", "csv",
            "ppt", "pptx", "odp", "epub", "pages", "numbers", "key",
        )
        private val PHOTO_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "avif")
        private val VIDEO_EXT = setOf("mp4", "mov", "mkv", "webm", "avi", "3gp", "m4v")
        private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac")

        fun of(name: String, mime: String): MediaKind {
            val m = mime.lowercase()
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                m.startsWith("image/") || ext in PHOTO_EXT -> PHOTO
                m.startsWith("video/") || ext in VIDEO_EXT -> VIDEO
                m.startsWith("audio/") || ext in AUDIO_EXT -> AUDIO
                m.startsWith("text/") || m == "application/pdf" || ext in DOCUMENT_EXT -> DOCUMENT
                else -> OTHER
            }
        }
    }
}
