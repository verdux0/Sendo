package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Lo que un servidor anuncia en la red local para que lo encuentren (C5-18). */
data class Announcement(
    val name: String,
    val ipv4: String,
    val port: Int,
    /** Ruta de entrada con su token: `/s/…`. */
    val path: String,
    /** Cuándo arrancó: el más antiguo de la red tiene la #ayuda. */
    val since: Long,
)

/** Otro servidor Sendo encontrado en la red. */
data class FoundServer(val name: String, val link: String, val since: Long)

/**
 * Anunciar y descubrir servidores Sendo en la misma red. Solo dentro de la red local: no sale
 * nada a internet. Si el móvil o la red no lo permiten, simplemente no se encuentra a nadie y
 * queda el QR.
 */
interface ServerDiscovery {
    /** Anuncia este servidor hasta que se cierre lo devuelto. */
    fun announce(announcement: Announcement): AutoCloseable

    /** Los servidores que se ven ahora; se actualiza al aparecer o desaparecer uno. */
    fun browse(): Flow<List<FoundServer>>

    /**
     * Contesta por [host] (`nombre.local`) con [ip] hasta que se cierre lo devuelto (v2). Es un
     * extra: si no se puede, no pasa nada.
     */
    fun announceHost(host: String, ip: Inet4Address): AutoCloseable = AutoCloseable {}

    object None : ServerDiscovery {
        override fun announce(announcement: Announcement) = AutoCloseable {}

        override fun browse(): Flow<List<FoundServer>> = flowOf(emptyList())
    }
}

/** Un enlace de servidor ya comprobado: dónde está y cuál es (su token). [gallery] para `/g/`. */
data class ServerLink(val host: String, val port: Int, val token: String, val gallery: Boolean = false) {
    /** `http://ip:puerto`, la base para las demás rutas del servidor. */
    val origin: String get() = "http://$host:$port"

    /** La entrada del servidor: `http://ip:puerto/s/{token}`. */
    val entry: String get() = "$origin/s/$token"
}

/** Reglas comunes del anuncio: lo que se acepta de otros, para no abrir nada fuera de la red local. */
object DiscoveryRules {
    const val SERVICE_TYPE = "_sendo._tcp"
    const val KEY_NAME = "n"
    const val KEY_PATH = "p"
    const val KEY_SINCE = "t"

    /** IP en la que escucha el servidor (R7-04): con dos redes a la vez, la que resuelve mDNS puede no ser. */
    const val KEY_ADDR = "a"
    const val MAX_NAME = 32

    private val PATH = Regex("^/s/[A-Za-z0-9_-]{4,128}$")

    /** Enlace de un servidor anunciado, o null si algo no cuadra (IP pública, ruta rara, puerto). */
    fun link(ipv4: String, port: Int, path: String?): String? {
        if (port !in 1..65_535 || path == null || !PATH.matches(path)) return null
        val address = parseIpv4(ipv4) ?: return null
        if (!InterfaceResolver.isPrivate(address)) return null
        return "http://$ipv4:$port$path"
    }

    /**
     * Si [url] es la entrada de un servidor Sendo de la red local (`http://IP-privada:puerto/s/…`),
     * con o sin fragmento. La app solo deja navegar a estos enlaces fuera de su propio servidor (R7-03).
     */
    fun isServerLink(url: String): Boolean =
        serverLink(url)?.takeIf { !it.gallery }?.let { url.substringBefore('#') == it.entry } == true

    /**
     * La única regla para leer un enlace de Sendo: `http://IP-privada[:puerto]/s|g/{token}`, con
     * más ruta (las páginas del servidor), consulta o fragmento opcionales. Sin puerto vale el 80, como en el navegador.
     * Null si no es un enlace de un servidor de la red local.
     */
    fun serverLink(url: String): ServerLink? {
        val m = SERVER_LINK.matchEntire(url.trim()) ?: return null
        val port = m.groupValues[2].ifEmpty { "80" }.toIntOrNull()?.takeIf { it in 1..65_535 } ?: return null
        val address = parseIpv4(m.groupValues[1]) ?: return null
        if (!InterfaceResolver.isPrivate(address)) return null
        return ServerLink(m.groupValues[1], port, m.groupValues[4], gallery = m.groupValues[3] == "g")
    }

    private val SERVER_LINK =
        Regex("^http://([0-9.]{7,15})(?::([0-9]{1,5}))?/([sg])/([A-Za-z0-9_-]{4,128})(?:/[^?#]*)?(?:[?#].*)?$")

    /** Solo cuatro números de 0 a 255: nunca se resuelve un nombre por DNS. */
    private fun parseIpv4(text: String): Inet4Address? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        parts.forEachIndexed { i, p ->
            val n = p.toIntOrNull()?.takeIf { it in 0..255 && p == it.toString() } ?: return null
            bytes[i] = n.toByte()
        }
        return InetAddress.getByAddress(bytes) as? Inet4Address
    }

    /** Nombre visible: sin caracteres de control y corto. */
    fun name(raw: String?): String = raw.orEmpty()
        .map { if (it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()) ' ' else it }
        .joinToString("").trim().take(MAX_NAME).ifEmpty { "Sendo" }
}
