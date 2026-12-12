package io.github.verdux0.sendo.core.network

import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Busca servidores Sendo en la red preguntando a cada dirección (R7-06), para cuando el router o
 * un repetidor no dejan pasar el anuncio mDNS. Solo la subred /24 del móvil y solo `GET /sendo`,
 * que responde sin token con lo mismo que ya va en el anuncio. Nunca sale de la red local.
 */
class SubnetProbe(
    private val ports: List<Int> = DEFAULT_PORTS,
    private val fetch: suspend (String) -> String? = ::httpGet,
) {
    /** Los servidores que responden, del más antiguo al más nuevo. */
    suspend fun find(self: Inet4Address): List<FoundServer> = coroutineScope {
        val gate = Semaphore(PARALLEL)
        hosts(self).flatMap { host -> ports.map { host to it } }
            .map { (host, port) ->
                async {
                    gate.withPermit {
                        fetch("http://$host:$port/sendo")?.let { parse(host, port, it) }
                    }
                }
            }
            .awaitAll()
            .filterNotNull()
            .sortedBy { it.since }
    }

    companion object {
        val DEFAULT_PORTS = listOf(8080, 8081)
        private const val PARALLEL = 96
        private const val TIMEOUT_MILLIS = 400
        private const val MAX_BODY = 1024

        /** Las demás direcciones de la /24 del móvil (de .1 a .254), solo si es una red privada. */
        fun hosts(self: Inet4Address): List<String> {
            if (!InterfaceResolver.isPrivate(self)) return emptyList()
            val b = self.address.map { it.toInt() and 0xFF }
            val prefix = "${b[0]}.${b[1]}.${b[2]}."
            return (1..254).filter { it != b[3] }.map { prefix + it }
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

        private suspend fun httpGet(url: String): String? = withContext(Dispatchers.IO) {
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
}
