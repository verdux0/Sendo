package io.github.verdux0.sendo.core.network

import java.net.Inet4Address

/** Qué ha pasado con la red de una sesión desde la última vez que se miró (R7-01). */
sealed interface NetCheck {
    /** La IP sigue en una interfaz activa: nada que hacer. */
    data object Same : NetCheck

    /** La misma red sigue, pero el móvil tiene otra IP (reconexión, renovación del router). */
    data class Moved(val ipv4: Inet4Address) : NetCheck

    /** La red ya no está: el hotspot se ha apagado o el móvil ha salido de la Wi-Fi. */
    data object Lost : NetCheck
}

/**
 * Vigila la red sobre la que escucha el servidor (R7-01). El servidor está atado a una IP fija
 * (nunca 0.0.0.0); si esa IP desaparece, sin esto la sesión seguiría «compartiendo» en una
 * dirección muerta y la página reintentaría para siempre.
 */
object NetWatch {
    fun check(current: Inet4Address, mode: NetMode, candidates: List<InterfaceAddress>): NetCheck {
        val usable = candidates.filter { it.isUp && !it.isLoopback }
        if (usable.any { it.address == current }) return NetCheck.Same
        val next = when (mode) {
            // El hotspot propio no cambia de IP: si su dirección ya no está, se ha apagado.
            NetMode.HOTSPOT_LOCAL -> null

            NetMode.TETHERING -> InterfaceResolver.pick(
                usable.filter { it.name in InterfaceResolver.HOTSPOT_NAMES },
                InterfaceResolver.HOTSPOT_NAMES,
            )

            NetMode.SAME_WIFI -> InterfaceResolver.pick(
                usable.filter { it.name in InterfaceResolver.WIFI_NAMES },
                InterfaceResolver.WIFI_NAMES,
            )
        }
        return next?.let { NetCheck.Moved(it) } ?: NetCheck.Lost
    }

    /** Comprobaciones seguidas que tienen que fallar antes de actuar (un salto de antena dura poco). */
    const val CONFIRMATIONS = 2

    /** Cada cuánto se mira la red. */
    const val INTERVAL_MILLIS = 3_000L
}
