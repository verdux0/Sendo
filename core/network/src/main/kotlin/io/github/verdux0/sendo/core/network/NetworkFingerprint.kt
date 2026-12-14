package io.github.verdux0.sendo.core.network

import java.security.MessageDigest
import java.util.Locale

/**
 * Huella de una Wi-Fi para reconocerla al volver (v2, fase 4: historial de lo compartido). El
 * nombre de la Wi-Fi no basta (hay mil «MOVISTAR_1234» y Android solo lo da con permiso de
 * ubicación) y la dirección física de la antena cambia entre repetidores.
 *
 * - Si el router anuncia una dirección IPv6 local hecha con su dirección física (`…ff:fe…`, lo
 *   normal), esa dirección y la puerta de enlace bastan: es del router y no de la antena.
 * - Si no, nombre de la Wi-Fi + puerta de enlace + tamaño de la subred.
 *
 * Que dos redes distintas den la misma huella es raro y solo cuesta una pregunta de más.
 */
object NetworkFingerprint {
    fun of(ssid: String?, gateway: String?, prefix: Int?, routerV6: String?): String? {
        val gw = gateway?.takeIf { it.isNotBlank() } ?: return null
        val router = routerV6?.lowercase(Locale.ROOT)?.substringBefore('%')?.takeIf(::fromHardware)
        val parts = if (router != null) {
            listOf("v6", gw, router)
        } else {
            listOf("v4", ssid?.trim().orEmpty(), gw, prefix?.toString().orEmpty())
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\n").toByteArray(Charsets.UTF_8))
        return digest.take(BYTES).joinToString("") { "%02x".format(it) }
    }

    /** Dirección local (`fe80::`) hecha con la dirección física: `xxxx:xxff:fexx:xxxx`. */
    internal fun fromHardware(v6: String): Boolean {
        if (!v6.startsWith("fe80:")) return false
        val groups = v6.substringAfter("::", v6.substringAfter("fe80:")).split(':').filter { it.isNotEmpty() }
        if (groups.size < 3) return false
        val (a, b) = groups.takeLast(3).let { it[0] to it[1] }
        return a.padStart(4, '0').endsWith("ff") && b.padStart(4, '0').startsWith("fe")
    }

    private const val BYTES = 12
}
