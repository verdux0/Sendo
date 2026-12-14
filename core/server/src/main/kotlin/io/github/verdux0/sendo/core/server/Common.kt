package io.github.verdux0.sendo.core.server

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.SecureRandom
import java.util.Base64

// Ayudantes que usan varias rutas del servidor.

/** Id aleatorio en base64url sin relleno: tokens, ids de archivo, billetes. */
internal fun randomId(random: SecureRandom, bytes: Int): String {
    val raw = ByteArray(bytes)
    random.nextBytes(raw)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
}

/** Lee como mucho [max] bytes; null si el cuerpo es más largo. */
internal fun readCapped(input: InputStream, max: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8_192)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
        if (out.size() > max) return null
    }
    return out.toByteArray()
}

internal fun readCappedText(input: InputStream, max: Int): String? = readCapped(input, max)?.toString(Charsets.UTF_8)

/** Respuesta de texto con el motivo de un rechazo y su código HTTP. */
internal suspend fun ApplicationCall.reject(rejection: UploadRejection) {
    respondText(
        rejection.message,
        ContentType.Text.Plain.withCharset(Charsets.UTF_8),
        HttpStatusCode.fromValue(rejection.status),
    )
}

/** Un archivo de `resources/web`; falla al arrancar si falta (es parte del APK). */
internal fun webResource(name: String): String = WebI18n::class.java.getResourceAsStream("/web/$name")
    ?.bufferedReader(Charsets.UTF_8)
    ?.use { it.readText() }
    ?: error("Falta el recurso web/$name")
