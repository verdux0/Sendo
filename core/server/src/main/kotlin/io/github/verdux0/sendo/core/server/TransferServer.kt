package io.github.verdux0.sendo.core.server

import java.io.InputStream
import java.net.Inet4Address
import kotlinx.coroutines.flow.Flow

/**
 * Un archivo que se sirve sin copiarlo. En Android lo implementa [ContentUriFile]
 * leyendo directamente del `content://` que eligió el usuario.
 */
interface ServedFile {
    val name: String

    /** Tamaño en bytes; null si el proveedor no lo sabe (entonces no hay rangos HTTP). */
    val size: Long?

    val mime: String

    /** Abre el archivo situado en [offset]. Quien llama cierra el flujo. */
    fun openAt(offset: Long): InputStream
}

/** Servidor de una sesión (Ktor CIO en [KtorTransferServer]). */
interface TransferServer {
    /**
     * Arranca en [host], nunca en 0.0.0.0, y publica la [library] con un enlace que caduca
     * a los [ttlMillis] (null: no caduca; lo cierra la sesión). La biblioteca puede estar vacía:
     * los archivos se añaden después. Con [token] se reutiliza el enlace de antes (R7-01: la red
     * ha cambiado de IP y los pases siguen valiendo).
     */
    suspend fun start(
        host: Inet4Address,
        library: SharedLibrary,
        ttlMillis: Long? = null,
        extras: ServerExtras = ServerExtras(),
        token: String? = null,
    ): ServerHandle
}

data class ServerHandle(
    /** URL de entrada (`/s/{token}`): chat y salas desde la 1.1, o la galería sin chat. Va en el QR del enlace. */
    val linkUrl: String,
    val token: String,
    val events: Flow<ServerEvent>,
    val stop: suspend () -> Unit,
)

sealed interface ServerEvent {
    /** Alguien ha abierto la galería de la sesión. */
    data object PeerOpened : ServerEvent

    /** [sent] es el byte más lejano entregado hasta ahora de [itemId]. */
    data class Progress(val itemId: String, val sent: Long, val total: Long?) : ServerEvent

    /** Alguien ha recibido el último byte de [itemId] (cuenta una vez por archivo). */
    data class Completed(val itemId: String) : ServerEvent

    /** Alguien ha terminado de descargar el ZIP con todo. */
    data object ZipCompleted : ServerEvent

    /** Un visitante ha subido [itemId]. */
    data class Uploaded(val itemId: String) : ServerEvent

    /** El enlace ha caducado. */
    data object Expired : ServerEvent
}
