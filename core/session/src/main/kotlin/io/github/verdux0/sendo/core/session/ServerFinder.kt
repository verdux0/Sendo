package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.DiscoveryRules
import io.github.verdux0.sendo.core.network.FoundServer
import io.github.verdux0.sendo.core.network.SendoBeacon
import io.github.verdux0.sendo.core.network.ServerDiscovery
import io.github.verdux0.sendo.core.network.SubnetProbe
import java.net.Inet4Address
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * El único sitio que busca servidores Sendo en la red: la app (¿hay ya uno en esta Wi-Fi?), la
 * sesión (los demás servidores y la regla de un solo servidor por red, R7-07) y la espera tras
 * ceder el sitio usan este. Junta los dos caminos, el anuncio mDNS y las preguntas a la subred
 * (`GET /sendo`), con las mismas reglas: solo cuenta lo que responde de verdad, sin repetir un
 * servidor (mismo token) y del más antiguo al más nuevo.
 *
 * No se une a redes ni mira el Bluetooth: eso es de Android y de la app.
 */
class ServerFinder(
    private val mdns: ServerDiscovery,
    /** `GET` de un `/sendo`; se cambia en las pruebas. */
    private val fetch: suspend (String) -> String? = SendoBeacon::fetch,
) {
    private val subnet = SubnetProbe(fetch = fetch)

    /**
     * El servidor de la Wi-Fi ahora mismo, o null. A la vez el anuncio mDNS (el más antiguo que
     * responda) y las preguntas a la subred de [self], empezando por [hints] (el último servidor,
     * la puerta de enlace…). Gana el primero que llegue: en cada Wi-Fi hay un solo Sendo, así que
     * no se espera a barrer la red entera.
     */
    suspend fun first(self: Inet4Address?, hints: List<String> = emptyList()): FoundServer? = coroutineScope {
        val winner = CompletableDeferred<FoundServer?>()
        val byMdns = launch {
            mdns.browse().collect { list -> oldestAnswering(list)?.let(winner::complete) }
        }
        val bySubnet = launch {
            val found = self?.let { runCatching { subnet.first(it, hints) }.getOrNull() }
            if (found != null) {
                winner.complete(found)
            } else {
                // Nadie contestó a las preguntas: un poco más de margen para el anuncio mDNS.
                delay(MDNS_GRACE_MILLIS)
                winner.complete(null)
            }
        }
        val found = withTimeoutOrNull(FIRST_TIMEOUT_MILLIS) { winner.await() }
        byMdns.cancel()
        bySubnet.cancel()
        found
    }

    /**
     * Los servidores de la red mientras se escuche, del más antiguo al más nuevo: el anuncio mDNS
     * (solo los que responden) y, si hay [self], barridos de su subred cada [sweepEveryMillis]
     * durante [sweepForMillis]. Al acabar los barridos, sigue solo con mDNS.
     */
    fun watch(
        self: Inet4Address? = null,
        sweepEveryMillis: Long = SWEEP_EVERY_MILLIS,
        sweepForMillis: Long = Long.MAX_VALUE,
    ): Flow<List<FoundServer>> = channelFlow {
        val lock = Mutex()
        var fromMdns = emptyList<FoundServer>()
        var fromSweep = emptyList<FoundServer>()
        suspend fun publish() = send(lock.withLock { merge(fromMdns + fromSweep) })
        launch {
            mdns.browse().collect { list ->
                val answering = list.filter { SendoBeacon.answers(it.link, fetch) }
                lock.withLock { fromMdns = answering }
                publish()
            }
        }
        if (self != null) {
            launch {
                // Se cuenta en barridos, no en reloj: así también vale con el tiempo de las pruebas.
                val sweeps = if (sweepForMillis ==
                    Long.MAX_VALUE
                ) {
                    Long.MAX_VALUE
                } else {
                    sweepForMillis / sweepEveryMillis + 1
                }
                var done = 0L
                while (done++ < sweeps) {
                    val found = runCatching { subnet.find(self) }.getOrDefault(emptyList())
                    lock.withLock { fromSweep = found }
                    publish()
                    delay(sweepEveryMillis)
                }
                lock.withLock { fromSweep = emptyList() }
                publish()
            }
        }
    }

    /**
     * El servidor con [token] en [ip], en cuanto responda: hasta [tries] intentos separados
     * [stepMillis]. Para entrar en el que tomó el relevo tras ceder el sitio.
     */
    suspend fun locate(
        ip: String,
        token: String,
        tries: Int = LOCATE_TRIES,
        stepMillis: Long = LOCATE_STEP_MILLIS,
    ): FoundServer? {
        repeat(tries) {
            SendoBeacon.probe(ip, token, fetch = fetch)?.let { return it }
            delay(stepMillis)
        }
        return null
    }

    private suspend fun oldestAnswering(list: List<FoundServer>): FoundServer? =
        list.sortedBy { it.since }.firstOrNull { SendoBeacon.answers(it.link, fetch) }

    companion object {
        const val MDNS_GRACE_MILLIS = 1_500L
        const val FIRST_TIMEOUT_MILLIS = 6_000L
        const val SWEEP_EVERY_MILLIS = 30_000L
        const val LOCATE_TRIES = 20
        const val LOCATE_STEP_MILLIS = 500L

        /** Sin repetidos por token (el mismo servidor anunciado y encontrado), del más antiguo al más nuevo. */
        fun merge(found: List<FoundServer>): List<FoundServer> =
            found.sortedBy { it.since }.distinctBy { DiscoveryRules.serverLink(it.link)?.token ?: it.link }
    }
}
