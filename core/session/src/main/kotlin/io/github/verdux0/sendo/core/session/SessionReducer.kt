package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.server.ServerEvent

/** Transiciones puras de la sesión ante los eventos del servidor (S5-01). */
object SessionReducer {
    fun reduce(current: SessionState, event: ServerEvent): SessionState {
        // Solo una sesión compartiendo cambia; una cerrada no vuelve a abrirse por un evento tardío.
        if (current !is SessionState.Sharing) return current
        return when (event) {
            ServerEvent.PeerOpened -> current.copy(peerOpened = true)

            is ServerEvent.Progress -> current.copy(transfer = Transfer(event.itemId, event.sent, event.total))

            is ServerEvent.Completed -> current.copy(
                completedDownloads = current.completedDownloads + 1,
                transfer = current.transfer?.takeUnless { it.itemId == event.itemId },
            )

            ServerEvent.ZipCompleted -> current.copy(completedDownloads = current.completedDownloads + 1)

            is ServerEvent.Uploaded -> current.copy(uploadsReceived = current.uploadsReceived + 1)

            ServerEvent.Expired -> finish(current, EndReason.EXPIRED)
        }
    }

    /** Estado final al caducar o quedar inactiva, recordando cuántas descargas hubo. */
    fun finish(current: SessionState, reason: EndReason, yieldedTo: String? = null): SessionState = when (current) {
        is SessionState.Sharing -> SessionState.Finished(reason, current.completedDownloads, yieldedTo)
        SessionState.StartingNetwork -> SessionState.Finished(reason, 0, yieldedTo)
        else -> current
    }
}
