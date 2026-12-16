package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.LocalNetwork
import io.github.verdux0.sendo.core.server.ServedFile

/** Estados de una sesión. Las transiciones están en [SessionReducer]. */
sealed interface SessionState {
    data object Idle : SessionState

    /** Consiguiendo red y arrancando el servidor; la biblioteca ya puede tener archivos. */
    data object StartingNetwork : SessionState

    /**
     * Red y servidor listos; la biblioteca se llena desde la app o desde la web.
     * [wifiQr] es el texto del QR de red (null en la misma Wi-Fi); [linkQr] es la URL de la galería.
     * [peerOpened] pasa a true cuando alguien abre la galería. [fallbackFrom] es el error del modo A
     * cuando la sesión ha pasado sola a la Wi-Fi actual (S7-03).
     */
    data class Sharing(
        val net: LocalNetwork,
        val wifiQr: String?,
        val linkQr: String,
        val peerOpened: Boolean = false,
        val fallbackFrom: Throwable? = null,
        val transfer: Transfer? = null,
        val completedDownloads: Int = 0,
        val uploadsReceived: Int = 0,
        /** Red cuyo QR se enseña: la propia o la del router que indicó el host (C5-12). */
        val knownWifi: KnownWifi? = null,
        /**
         * Dirección con la que la app abre su propio chat (C5-05): el enlace con el pase del host
         * en el fragmento, que nunca viaja por la red. Null si la sesión no tiene chat.
         */
        val hostChatUrl: String? = null,
        /**
         * Tras tomar el relevo, el nickname del host de verdad (v2): este móvil solo sirve y sus
         * ajustes no se pueden cambiar. Null si este móvil es el host.
         */
        val inheritedFrom: String? = null,
        /** `http://nombre.local:puerto` mientras se anuncia (v2); null si no hay o el nombre no vale. */
        val localAddress: String? = null,
    ) : SessionState

    /**
     * La sesión terminó sola, sin error: red y servidor ya están cerrados. Con [EndReason.YIELDED],
     * [yieldedTo] es el enlace del servidor más antiguo al que se cedió el sitio (R7-07).
     */
    data class Finished(val reason: EndReason, val completedDownloads: Int, val yieldedTo: String? = null) :
        SessionState

    /**
     * [files] son los archivos del host, para reintentar con otro modo de red sin elegirlos otra vez.
     * Con [resuming], el intento era reactivar un servidor parado: [SendSession.resumable] sigue ahí
     * para reintentarlo (y [files] ya van dentro).
     */
    data class Failed(
        val reason: SessionError,
        val files: List<ServedFile> = emptyList(),
        val resuming: Boolean = false,
    ) : SessionState
}

/** La última descarga en curso: [sent] de [total] bytes de [itemId]. */
data class Transfer(val itemId: String, val sent: Long, val total: Long?)

enum class EndReason {
    /** El enlace caducó (solo si la sesión tiene caducidad fija). */
    EXPIRED,

    /** Nadie hizo nada durante 10 minutos. */
    IDLE,

    /** La red del servidor se apagó o desapareció y no se pudo seguir en otra IP (R7-01). */
    NETWORK_LOST,

    /** Había otro servidor más antiguo en la red del local y este le cedió el sitio (R7-07). */
    YIELDED,
}

sealed interface SessionError {
    data class NoNetwork(val cause: Throwable?) : SessionError

    data class ServerFailed(val cause: Throwable) : SessionError
}

/** Estados en los que hay red y servidor abiertos (y servicio en primer plano). */
val SessionState.isActive: Boolean
    get() = this is SessionState.StartingNetwork || this is SessionState.Sharing
