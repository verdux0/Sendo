package io.github.verdux0.sendo.core.server

import java.net.URLEncoder
import java.util.Locale

/** Galería de la sesión (B4-03) y utilidades de texto para las respuestas. */
object ReceptorPage {
    private val template: String by lazy {
        ReceptorPage::class.java.getResourceAsStream("/web/biblioteca.html")
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            ?.let(WebI18n::inline)
            ?: error("Falta el recurso web/biblioteca.html")
    }

    /** La página no lleva datos de archivos: los pide a `/api/files/{token}` y los pinta con textContent. */
    fun render(share: Share): String = template.replace("{{TOKEN}}", share.token)

    val expiredPage: String = """
        <!doctype html>
        <html lang="es"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1"><title>Sendo</title></head>
        <body style="font-family: sans-serif; padding: 1.5rem; background: #070807; color: #eef2ee">
        <h1>Este enlace ha caducado</h1>
        <p style="color: #8c958e">Pide a quien te lo envía que genere uno nuevo.</p>
        </body></html>
    """.trimIndent()

    /** Lista de la biblioteca para la galería (B4-02). */
    fun filesJson(library: SharedLibrary, host: PassRef? = null): String = buildString {
        val policy = library.uploadPolicy
        append("{\"uploadsAllowed\":").append(library.uploadsAllowed.value)
        append(",\"maxUploadBytes\":").append(policy?.maxFileBytes ?: 0)
        append(",\"files\":[")
        library.items.value.forEachIndexed { i, item ->
            if (i > 0) append(',')
            val file = item.file
            append("{\"id\":\"").append(json(item.id)).append('"')
            append(",\"name\":\"").append(json(file.name)).append('"')
            append(",\"size\":").append(file.size?.toString() ?: "null")
            append(",\"mime\":\"").append(json(file.mime)).append('"')
            append(",\"kind\":\"").append(MediaKind.of(file.name, file.mime).id).append('"')
            append(",\"label\":\"").append(json(item.label)).append('"')
            when (val owner = item.owner) {
                Owner.Host -> {
                    append(",\"owner\":\"host\",\"ownerName\":null")
                    host?.let { append(",\"byId\":\"").append(json(it.id)).append('"') }
                }

                is Owner.Visitor -> {
                    append(",\"owner\":\"visitor\",\"ownerName\":\"").append(json(owner.nickname)).append('"')
                    owner.passId?.let { append(",\"byId\":\"").append(json(it)).append('"') }
                }
            }
            append(",\"added\":").append(item.addedAtMillis)
            if (item.autoName) append(",\"auto\":true")
            (file as? RemoteFile)?.let { remote ->
                // Por referencia (v2): «away» si su dueño se fue (la galería lo pinta en gris).
                append(",\"ref\":true")
                if (!remote.sharer.present) append(",\"away\":true")
                append(",\"via\":\"").append(if (remote.sharer.direct != null) "directo" else "servidor").append('"')
            }
            append('}')
        }
        append("]}")
    }

    /** Un archivo como JSON, para responder a una subida. */
    fun itemJson(item: LibraryItem): String = "{\"id\":\"${json(item.id)}\",\"name\":\"${json(item.file.name)}\"}"

    /** `attachment` (o `inline`) con nombre ASCII de respaldo y `filename*` en UTF-8 (RFC 6266). */
    fun contentDisposition(name: String, inline: Boolean = false): String {
        val ascii = name.map { if (it.code in 0x20..0x7E && it != '"' && it != '\\') it else '_' }.joinToString("")
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        val type = if (inline) "inline" else "attachment"
        return "$type; filename=\"$ascii\"; filename*=UTF-8''$encoded"
    }

    fun humanSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes / 1024.0
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return String.format(Locale.forLanguageTag("es-ES"), "%.1f %s", value, units[unit])
    }

    fun html(text: String): String = buildString(text.length) {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }

    fun json(text: String): String = buildString(text.length) {
        for (c in text) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c.code < 0x20 -> append(String.format(Locale.ROOT, "\\u%04x", c.code))
                else -> append(c)
            }
        }
    }
}
