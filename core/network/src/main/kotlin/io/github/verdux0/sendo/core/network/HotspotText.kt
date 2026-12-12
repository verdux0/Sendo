package io.github.verdux0.sendo.core.network

/** Utilidades puras para los datos del hotspot. */
object HotspotText {
    /** Quita las comillas con las que Android devuelve a veces el nombre o la clave de la red. */
    fun cleanSsid(raw: String?): String {
        val s = raw?.trim().orEmpty()
        return if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s.substring(1, s.length - 1) else s
    }
}
