package io.github.verdux0.sendo.core.network

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * La señal de un servidor Sendo: `GET /sendo` en uno de [PORTS] contesta sin token con su nombre,
 * la ruta de su enlace y desde cuándo funciona. Es la única forma de preguntarle a una dirección
 * si hay un Sendo y cuál: la usan la búsqueda por la subred, el relevo y la app al comprobar un
 * enlace. La página del chat hace lo mismo en JavaScript con los puertos que le pasa el servidor.
 */
object SendoBeacon {
    /** Donde se pone el servidor (el primero libre) y donde lo buscan los demás: siempre la misma lista. */
    val PORTS = listOf(8080, 8081, 8082, 8083)

    /** Peticiones a la vez en un barrido. */
    const val PARALLEL = 128

    private const val TIMEOUT_MILLIS = 400
    private const val MAX_BODY = 1024
    private val PROBE_IO = Dispatchers.IO.limitedParallelism(PARALLEL)

    fun url(host: String, port: Int) = "http://$host:$port/sendo"

    /**
     * El servidor de [host], probando [ports] en orden; con [token], solo si es ese servidor.
     * Null si nadie contesta o no es de Sendo.
     */
    suspend fun probe(
        host: String,
        token: String? = null,
        ports: List<Int> = PORTS,
        fetch: suspend (String) -> String? = ::fetch,
    ): FoundServer? = ports.firstNotNullOfOrNull { port ->
        fetch(url(host, port))?.let { parse(host, port, it) }
            ?.takeIf { token == null || DiscoveryRules.serverLink(it.link)?.token == token }
    }

    /**
     * Si el servidor de [link] sigue ahí: pregunta a su `/sendo` (no a la página, que contaría como
     * una visita) y comprueba que es el mismo token.
     */
    suspend fun answers(link: String, fetch: suspend (String) -> String? = ::fetch): Boolean {
        val server = DiscoveryRules.serverLink(link) ?: return false
        return probe(server.host, server.token, listOf(server.port), fetch) != null
    }

    /** Lee la respuesta de `GET /sendo`; null si no es de Sendo o algo no cuadra. */
    fun parse(host: String, port: Int, body: String): FoundServer? {
        val path = Regex("\"p\":\"(/s/[A-Za-z0-9_-]{4,128})\"").find(body)?.groupValues?.get(1) ?: return null
        val link = DiscoveryRules.link(host, port, path) ?: return null
        val since = Regex("\"t\":(\\d{1,19})").find(body)?.groupValues?.get(1)?.toLongOrNull() ?: Long.MAX_VALUE
        val name = Regex("\"n\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(body)?.groupValues?.get(1)?.let(::unescape)
        return FoundServer(DiscoveryRules.name(name), link, since)
    }

    private fun unescape(text: String): String = buildString {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '\\' || i + 1 >= text.length) {
                append(c)
                i++
                continue
            }
            when (val n = text[i + 1]) {
                'u' -> {
                    text.substring(i + 2, minOf(i + 6, text.length)).toIntOrNull(16)?.let { append(it.toChar()) }
                    i += 6
                    continue
                }

                'n', 'r', 't' -> append(' ')

                else -> append(n)
            }
            i += 2
        }
    }

    /** `GET` corto (400 ms) por la red local; el texto, con tope, o null. */
    suspend fun fetch(url: String): String? = withContext(PROBE_IO) {
        runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = TIMEOUT_MILLIS
            c.readTimeout = TIMEOUT_MILLIS
            c.instanceFollowRedirects = false
            try {
                if (c.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                c.inputStream.use { input ->
                    // readNBytes es de Android 13: se lee a mano, con tope.
                    val buf = ByteArray(MAX_BODY)
                    var n = 0
                    while (n < MAX_BODY) {
                        val r = input.read(buf, n, MAX_BODY - n)
                        if (r < 0) break
                        n += r
                    }
                    String(buf, 0, n, Charsets.UTF_8)
                }
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }
}
