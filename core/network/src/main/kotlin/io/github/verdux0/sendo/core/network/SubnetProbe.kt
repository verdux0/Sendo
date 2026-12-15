package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Busca servidores Sendo en la red preguntando a cada dirección (R7-06), para cuando el router o
 * un repetidor no dejan pasar el anuncio mDNS. Solo la subred /24 del móvil y solo `GET /sendo`,
 * que responde sin token con lo mismo que ya va en el anuncio. Nunca sale de la red local.
 */
class SubnetProbe(
    private val ports: List<Int> = SendoBeacon.PORTS,
    private val fetch: suspend (String) -> String? = SendoBeacon::fetch,
) {
    /** Los servidores que responden, del más antiguo al más nuevo. */
    suspend fun find(self: Inet4Address): List<FoundServer> = coroutineScope {
        val gate = Semaphore(PARALLEL)
        targets(hosts(self))
            .map { (host, port) ->
                async {
                    gate.withPermit {
                        fetch(SendoBeacon.url(host, port))?.let { SendoBeacon.parse(host, port, it) }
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
     * falta esperar a los otros. Una pista fuera de la /24 se pregunta igual si está en la misma /16:
     * en las redes grandes (oficinas, residencias) el servidor puede estar en otra /24, y el barrido
     * no llegaría nunca a él.
     */
    suspend fun first(self: Inet4Address, hints: List<String> = emptyList()): FoundServer? = coroutineScope {
        val all = hosts(self)
        val ordered = (hints.filter { it in all || (all.isNotEmpty() && sameSlash16(self, it)) } + all).distinct()
        val winner = CompletableDeferred<FoundServer?>()
        val gate = Semaphore(PARALLEL)
        // Semaphore reparte los permisos por orden de llegada: las pistas van primero.
        val jobs = targets(ordered).map { (host, port) ->
            launch {
                gate.withPermit {
                    if (winner.isCompleted) return@withPermit
                    fetch(SendoBeacon.url(host, port))?.let { SendoBeacon.parse(host, port, it) }?.let(winner::complete)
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
        /**
         * Peticiones a la vez. Con Dispatchers.IO a secas el tope real era 64 hilos; con su propio
         * reparto (el de [SendoBeacon.fetch]) la /24 entera se pregunta en unas pocas tandas de 400 ms.
         */
        private const val PARALLEL = SendoBeacon.PARALLEL

        /** Las demás direcciones de la /24 del móvil (de .1 a .254), solo si es una red privada. */
        fun hosts(self: Inet4Address): List<String> {
            if (!InterfaceResolver.isPrivate(self)) return emptyList()
            val b = self.address.map { it.toInt() and 0xFF }
            val prefix = "${b[0]}.${b[1]}.${b[2]}."
            return (1..254).filter { it != b[3] }.map { prefix + it }
        }

        /** [host] son cuatro números y comparte los dos primeros con [self] (sin DNS). */
        private fun sameSlash16(self: Inet4Address, host: String): Boolean {
            val parts = host.split('.').map { it.toIntOrNull() }
            if (parts.size != 4 || parts.any { it == null || it !in 0..255 } || host == self.hostAddress) return false
            val b = self.address.map { it.toInt() and 0xFF }
            return parts[0] == b[0] && parts[1] == b[1]
        }
    }
}
