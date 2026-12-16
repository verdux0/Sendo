package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.NetMode
import io.github.verdux0.sendo.core.server.ServedFile

/**
 * Lo que queda de un servidor parado para reactivarlo (v2): el mismo enlace (token), la copia del
 * chat (pases, salas, roles e historial reciente) y los archivos del host de cada sala.
 *
 * Solo en memoria, como el chat: nunca va a disco y se pierde si Android cierra la app. Las subidas
 * de los visitantes no vuelven (se borran al parar, como siempre).
 */
class Resume internal constructor(
    /** Nombre del servidor al pararse. */
    val name: String,
    /** Red en la que estaba: la propia ([NetMode.HOTSPOT_LOCAL]) o una Wi-Fi que ya había. */
    val mode: NetMode,
    /** Cuándo se paró (reloj de la sesión). */
    val stoppedAt: Long,
    /** Salas que vuelven (sin contar la #ayuda); 0 si la sesión no tenía chat. */
    val rooms: Int,
    /** Archivos del host que vuelven, de todas las salas. */
    val files: Int,
    internal val token: String,
    internal val since: Long,
    internal val snapshot: String?,
    /** Archivos del host por sala; la clave vacía es la biblioteca de la sesión (la sala principal). */
    internal val hostFiles: Map<String, List<ServedFile>>,
) {
    /** Los archivos del host que vuelven: la app no debe soltar su permiso de lectura mientras tanto. */
    val servedFiles: List<ServedFile> get() = hostFiles.values.flatten()
}
