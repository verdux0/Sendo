package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Cómo se ha conseguido la red local sobre la que se sirve el archivo. */
enum class NetMode {
    /** Modo A: hotspot solo local creado por la app. */
    HOTSPOT_LOCAL,

    /** Modo B: hotspot del sistema que el usuario ha activado en Ajustes. */
    TETHERING,

    /** Modo C: los dos móviles ya están en la misma Wi-Fi. */
    SAME_WIFI,
}

/**
 * Red lista para servir. [ssid] y [passphrase] son null en [NetMode.SAME_WIFI],
 * donde solo hace falta el QR del enlace.
 */
data class LocalNetwork(
    val mode: NetMode,
    val ssid: String?,
    val passphrase: String?,
    val ipv4: Inet4Address,
    /** Cifrado de la red propia, si el sistema lo dice (Android 11+). null: no se sabe. */
    val security: WifiSecurity? = null,
    /**
     * Emite cuando el sistema quita esta red por su cuenta (por ejemplo, Android apaga el hotspot
     * solo local). La sesión la sigue para cerrarse en vez de seguir «compartiendo» sin red.
     */
    val lost: Flow<Unit> = emptyFlow(),
    val close: suspend () -> Unit,
)

/** Cifrado de la Wi-Fi propia (C5-06), para enseñarlo en la pantalla. */
enum class WifiSecurity {
    OPEN,
    WPA2,

    /** WPA3 que deja entrar también a móviles antiguos con WPA2. */
    WPA3_TRANSITION,
    WPA3,
}

/** Una forma de conseguir red. Cada modo (A, B, C) tendrá su implementación. */
interface NetworkSource {
    val mode: NetMode

    /** Devuelve la red o lanza [NetError]. */
    suspend fun acquire(): LocalNetwork
}

/** Errores tipados de red, para que la interfaz explique qué hacer. */
sealed class NetError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Incompatible(detail: String) : NetError(detail)

    class NoChannel : NetError("No hay canal Wi-Fi libre para el hotspot")

    class Forbidden(detail: String) : NetError(detail)

    class NoNetwork : NetError("No hay ninguna red local disponible")

    class Generic(cause: Throwable) : NetError(cause.message ?: "Error de red", cause)
}
