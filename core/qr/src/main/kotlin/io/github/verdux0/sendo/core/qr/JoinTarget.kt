package io.github.verdux0.sendo.core.qr

import java.net.URI
import java.net.URLDecoder

/** Qué es lo que alguien ha escaneado o pegado para unirse (C5-05). */
sealed interface JoinTarget {
    /**
     * Enlace de un servidor Sendo: se abre en la app. [url] va sin fragmento; [room] e [invite]
     * salen del QR de una sala (C5-08).
     */
    data class Link(val url: String, val room: String? = null, val invite: String? = null) : JoinTarget

    /** QR de la red: primero hay que conectarse a ella y después leer el del enlace. */
    data class Wifi(val ssid: String) : JoinTarget

    /** Ni una cosa ni otra: no se abre nada. */
    data object Unknown : JoinTarget

    companion object {
        /**
         * Solo se aceptan enlaces http a una dirección de red local con la ruta de Sendo
         * (`/s/…` o `/g/…`): la app nunca abre páginas de internet.
         */
        fun parse(raw: String): JoinTarget {
            val text = raw.trim()
            if (text.startsWith("WIFI:", ignoreCase = true)) {
                return wifiSsid(text)?.let { Wifi(it) } ?: Unknown
            }
            val uri = runCatching { URI(text) }.getOrNull() ?: return Unknown
            if (!uri.scheme.equals("http", ignoreCase = true)) return Unknown
            val host = uri.host ?: return Unknown
            if (!isLocalIpv4(host)) return Unknown
            val path = uri.rawPath.orEmpty()
            if (!SENDO_PATH.matches(path)) return Unknown
            val port = if (uri.port == -1) "" else ":${uri.port}"
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            val params = uri.rawFragment.orEmpty().split('&').mapNotNull {
                val k = it.substringBefore('=', "")
                val v = runCatching { URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }.getOrNull()
                if (k.isEmpty() || v == null) null else k to v
            }.toMap()
            val room = params["sala"]?.takeIf { ROOM.matches(it) }
            val invite = params["inv"]?.takeIf { room != null && CODE.matches(it) }
            return Link("http://$host$port$path$query", room, invite)
        }

        private val SENDO_PATH = Regex("^/[sg]/[A-Za-z0-9_-]{4,128}/?$")
        private val ROOM = Regex("^[\\p{Ll}\\p{Lo}\\p{N}_-]{2,24}$")
        private val CODE = Regex("^[A-Za-z0-9_-]{8,64}$")

        /** Rangos privados y de enlace local (RFC 1918 y 169.254/16). */
        fun isLocalIpv4(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val n = parts.map { p -> p.toIntOrNull()?.takeIf { it in 0..255 && p == it.toString() } ?: return false }
            return when {
                n[0] == 10 -> true
                n[0] == 172 && n[1] in 16..31 -> true
                n[0] == 192 && n[1] == 168 -> true
                n[0] == 169 && n[1] == 254 -> true
                else -> false
            }
        }

        private fun wifiSsid(text: String): String? {
            // WIFI:S:<ssid>;T:WPA;P:<pass>;; con \ escapando ; , : " y \.
            var i = text.indexOf("S:", ignoreCase = false).takeIf { it >= 0 } ?: return null
            i += 2
            val out = StringBuilder()
            while (i < text.length) {
                val c = text[i]
                if (c == '\\' && i + 1 < text.length) {
                    out.append(text[i + 1])
                    i += 2
                    continue
                }
                if (c == ';') break
                out.append(c)
                i++
            }
            return out.toString().takeIf { it.isNotEmpty() }
        }
    }
}
