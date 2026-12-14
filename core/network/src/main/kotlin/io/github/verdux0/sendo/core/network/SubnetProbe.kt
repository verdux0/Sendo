package io.github.verdux0.sendo.core.network

import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.URL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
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
        targets(hosts(self))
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

    /**
     * El primero que responda, o null (v2). Empieza por [hints] (el último servidor visto en esta
     * red, la puerta de enlace…), que en una red creada por un móvil suele ser el servidor, y para
     * todo lo demás en cuanto alguien contesta. En cada Wi-Fi solo hay un Sendo, así que no hace
     * falta esperar a los otros.
     */
    suspend fun first(self: Inet4Address, hints: List<String> = emptyList()): FoundServer? = coroutineScope {
        val all = hosts(self)
        val ordered = (hints.filter { it in all } + all).distinct()
        val winner = CompletableDeferred<FoundServer?>()
        val gate = Semaphore(PARALLEL)
        // Semaphore reparte los permisos por orden de llegada: las pistas van primero.
        val jobs = targets(ordered).map { (host, port) ->
            launch {
                gate.withPermit {
                    if (winner.isCompleted) return@withPermit
                    fetch("http://$host:$port/sendo")?.let { parse(host, port, it) }?.let(winner::complete)
                }
            }
        }
        launch {
            jobs.joinAll()
            winner.complete(null)
        }
        val found = winner.await()
        coroutineContext.cancelChildren()
        found
    }

    /** Primero todas las direcciones en el puerto habitual y después en el de reserva. */
    private fun targets(hosts: List<String>): List<Pair<String, Int>> =
        ports.flatMap { port -> hosts.map { it to port } }

    companion object {
        val DEFAULT_PORTS = listOf(8080, 8081)

        /**
         * Peticiones a la vez. Con Dispatchers.IO a secas el tope real era 64 hilos; con su propio
         * reparto ([PROBE_IO]) la /24 entera se pregunta en unas pocas tandas de 400 ms.
         */
        private const val PARALLEL = 128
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

        private val PROBE_IO = Dispatchers.IO.limitedParallelism(PARALLEL)

        private suspend fun httpGet(url: String): String? = withContext(PROBE_IO) {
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
