package io.github.verdux0.sendo.core.qr

/**
 * Texto del QR de red que entienden las cámaras de iPhone (iOS 11+) y Android (10+):
 * `WIFI:T:WPA;S:<ssid>;P:<clave>;;`, con `\ ; , : "` escapados con barra invertida.
 */
object WifiQr {
    fun encode(ssid: String, pass: String?, hidden: Boolean = false): String = buildString {
        append("WIFI:")
        if (pass.isNullOrEmpty()) append("T:nopass;") else append("T:WPA;")
        append("S:").append(escape(ssid)).append(';')
        if (!pass.isNullOrEmpty()) append("P:").append(escape(pass)).append(';')
        if (hidden) append("H:true;")
        append(';')
    }

    fun escape(value: String): String = buildString(value.length) {
        for (c in value) {
            if (c in SPECIAL) append('\\')
            append(c)
        }
    }

    private val SPECIAL = setOf('\\', ';', ',', ':', '"')
}
