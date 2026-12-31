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

    /**
     * QR de la red (`WIFI:`). Con Android 10 o superior la app se conecta sola con [password] y
     * busca el servidor; antes hay que conectarse a mano y leer el QR del enlace.
     */
    data class Wifi(val ssid: String, val password: String? = null, val security: WifiSecurity = WifiSecurity.WPA2) :
        JoinTarget

    /** Seguridad que dice el campo `T:` del QR. */
    enum class WifiSecurity { OPEN, WPA2, WPA3 }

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
                return wifi(text) ?: Unknown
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

        private fun wifi(text: String): Wifi? {
            val fields = wifiFields(text.substring(WIFI_PREFIX))
            val ssid = fields["S"]?.takeIf { it.isNotEmpty() } ?: return null
            val pass = fields["P"]?.takeIf { it.isNotEmpty() }
            val security = when (fields["T"]?.uppercase()) {
                "SAE", "WPA3" -> WifiSecurity.WPA3
                "NOPASS", "", null -> if (pass == null) WifiSecurity.OPEN else WifiSecurity.WPA2
                else -> WifiSecurity.WPA2
            }
            return Wifi(ssid, if (security == WifiSecurity.OPEN) null else pass, security)
        }

        /** `S:<ssid>;T:WPA;P:<pass>;;` en cualquier orden, con \ escapando ; , : " y \. */
        private fun wifiFields(body: String): Map<String, String> {
            val out = mutableMapOf<String, String>()
            var i = 0
            while (i < body.length && body[i] != ';') {
                val colon = body.indexOf(':', i).takeIf { it >= 0 } ?: break
                val key = body.substring(i, colon).uppercase()
                val value = StringBuilder()
                var j = colon + 1
                while (j < body.length && body[j] != ';') {
                    if (body[j] == '\\' && j + 1 < body.length) j++
                    value.append(body[j])
                    j++
                }
                out.putIfAbsent(key, value.toString())
                i = j + 1
            }
            return out
        }

        private const val WIFI_PREFIX = 5
    }
}
