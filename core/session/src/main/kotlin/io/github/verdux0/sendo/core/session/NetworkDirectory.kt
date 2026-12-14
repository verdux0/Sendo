package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.DiscoveryRules
import io.github.verdux0.sendo.core.network.FoundServer
import io.github.verdux0.sendo.core.server.Directory
import io.github.verdux0.sendo.core.server.PeerServer

/**
 * El directorio de la red visto desde un servidor (C5-18): los demás servidores y quién tiene la
 * #ayuda. Hay una sola #ayuda por red, la del servidor que arrancó antes; si empatan, decide el
 * enlace, para que todos lleguen a la misma conclusión sin hablar entre ellos.
 */
internal object NetworkDirectory {
    /**
     * [selfToken] identifica a este servidor (el token de `/s/{token}`, el mismo tras un cambio de
     * IP o un relevo). Su propio anuncio se quita por él, no por el enlace: el anuncio puede llegar
     * con otra IP o antes de que se sepa el enlace propio (v2). Dos servidores pueden llamarse igual,
     * así que el nombre nunca sirve para esto.
     */
    fun of(
        selfLink: String,
        selfSince: Long,
        found: List<FoundServer>,
        selfToken: String? = tokenOf(selfLink),
    ): Directory {
        val others = found
            .filter { it.link != selfLink && (selfToken == null || tokenOf(it.link) != selfToken) }
            .distinctBy { tokenOf(it.link) ?: it.link }
        val oldest = (others.map { it.since to it.link } + (selfSince to selfLink))
            .minWith(compareBy<Pair<Long, String>>({ it.first }, { it.second }))
        return Directory(
            peers = others.sortedBy { it.name.lowercase() }.map { PeerServer(it.name, it.link) },
            helpAt = oldest.second.takeIf { it != selfLink },
        )
    }

    /** El token de un enlace de servidor (`http://ip:puerto/s/{token}`), o null. */
    fun tokenOf(link: String): String? = DiscoveryRules.serverLink(link)?.token
}
