package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.FoundServer
import io.github.verdux0.sendo.core.server.Directory
import io.github.verdux0.sendo.core.server.PeerServer

/**
 * El directorio de la red visto desde un servidor (C5-18): los demás servidores y quién tiene la
 * #ayuda. Hay una sola #ayuda por red, la del servidor que arrancó antes; si empatan, decide el
 * enlace, para que todos lleguen a la misma conclusión sin hablar entre ellos.
 */
internal object NetworkDirectory {
    fun of(selfLink: String, selfSince: Long, found: List<FoundServer>): Directory {
        val others = found.filter { it.link != selfLink }.distinctBy { it.link }
        val oldest = (others.map { it.since to it.link } + (selfSince to selfLink))
            .minWith(compareBy<Pair<Long, String>>({ it.first }, { it.second }))
        return Directory(
            peers = others.sortedBy { it.name.lowercase() }.map { PeerServer(it.name, it.link) },
            helpAt = oldest.second.takeIf { it != selfLink },
        )
    }
}
