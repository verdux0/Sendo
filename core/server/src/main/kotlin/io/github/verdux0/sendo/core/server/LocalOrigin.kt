package io.github.verdux0.sendo.core.server

import java.net.URI

/**
 * Orígenes de navegador en los que el servidor confía. Las páginas de Sendo se sirven siempre
 * desde una dirección de la red local (IP privada o nombre `.local`); una web de internet abierta
 * en el mismo móvil tiene un origen público y no debe leer el enlace ni abrir el chat.
 */
internal object LocalOrigin {
    /** ¿[origin] (cabecera `Origin`) es una página servida desde la red local? */
    fun isLocal(origin: String?): Boolean {
        val uri = parse(origin) ?: return false
        if (uri.scheme != "http" && uri.scheme != "https") return false
        val host = uri.host?.lowercase()?.removePrefix("[")?.removeSuffix("]") ?: return false
        return host.endsWith(".local") || privateV4(host) || privateV6(host)
    }

    /** ¿[origin] es el mismo sitio que [host] (cabecera `Host`, con puerto si lo lleva)? */
    fun isSame(origin: String?, host: String?): Boolean {
        val uri = parse(origin) ?: return false
        val defaultPort = if (uri.scheme == "https") 443 else 80
        val wanted = parse("${uri.scheme}://" + (host ?: return false)) ?: return false
        return uri.host.equals(wanted.host, ignoreCase = true) &&
            (if (uri.port == -1) defaultPort else uri.port) == (if (wanted.port == -1) defaultPort else wanted.port)
    }

    private fun parse(origin: String?): URI? =
        origin?.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { URI(it) }.getOrNull() }

    private fun privateV4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val b = parts.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return false }
        return b[0] == 10 || b[0] == 127 ||
            (b[0] == 172 && b[1] in 16..31) ||
            (b[0] == 192 && b[1] == 168) ||
            (b[0] == 169 && b[1] == 254)
    }

    private fun privateV6(host: String): Boolean {
        if (':' !in host) return false
        if (host == "::1") return true
        val first = host.substringBefore(':').toIntOrNull(16) ?: return false
        // fe80::/10 enlace local, fc00::/7 únicas locales.
        return first and 0xffc0 == 0xfe80 || first and 0xfe00 == 0xfc00
    }
}
