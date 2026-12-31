package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.chat.ChatHub
import io.github.verdux0.sendo.core.chat.ChatLimits
import io.github.verdux0.sendo.core.chat.ChatListener
import io.github.verdux0.sendo.core.chat.FileRef
import io.github.verdux0.sendo.core.server.ChatConnection
import io.github.verdux0.sendo.core.server.ChatGateway
import io.github.verdux0.sendo.core.server.LibraryItem
import io.github.verdux0.sendo.core.server.MediaKind
import io.github.verdux0.sendo.core.server.Owner
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.server.SharedLibrary
import io.github.verdux0.sendo.core.server.UploadPolicy
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Lo que la app decide del chat al arrancar (C5-01, C5-15). */
data class ChatOptions(
    /** Nickname del host del servidor en su propio chat. */
    val hostNick: String,
    val serverName: String = ChatHub.DEFAULT_SERVER_NAME,
    /** Si los visitantes pueden crear salas. */
    val allowRooms: Boolean = true,
    /** Copia del chat de otro servidor cuando este toma el relevo (R7-12); null si empieza vacío. */
    val restore: String? = null,
    /**
     * La copia es de este mismo móvil (v2, reactivar un servidor parado): se vuelve a ser su host,
     * con su pase de antes y sus ajustes de ahora. False: es un relevo y solo se sirve.
     */
    val own: Boolean = false,
)

/** Wi-Fi conocida para el QR de la red cuando el servidor va por un router (modo C, C5-12). */
data class KnownWifi(val ssid: String, val passphrase: String?)

/**
 * El chat de una sesión y la biblioteca de cada sala (C5-01): crear una sala crea su biblioteca;
 * cerrarla la vacía y borra sus subidas. La sala principal usa la biblioteca de la sesión.
 */
internal class ChatRooms(
    options: ChatOptions,
    private val mainLibrary: SharedLibrary,
    private val uploadDir: File?,
    private val onActivity: () -> Unit,
    limits: ChatLimits = ChatLimits(),
) : ChatGateway {
    private val libraries = ConcurrentHashMap<String, SharedLibrary>()

    val hub = ChatHub(
        serverName = options.serverName,
        limits = limits,
        listener = object : ChatListener {
            override fun roomCreated(roomId: String) {
                libraries[roomId] = if (roomId == MAIN_ROOM) {
                    mainLibrary
                } else {
                    SharedLibrary(uploadDir?.let { UploadPolicy(File(File(it, ROOMS_DIR), roomId)) })
                }
            }

            override fun roomClosed(roomId: String) {
                libraries.remove(roomId)?.takeIf { it !== mainLibrary }?.clear()
            }

            override fun uploadsChanged(roomId: String, allowed: Boolean) {
                libraries[roomId]?.setUploadsAllowed(allowed)
            }

            override fun activity() = onActivity()
        },
        // v2: las citas `{f:id}` se resuelven contra la biblioteca de la sala.
        files = { roomId, fileId -> libraries[roomId]?.find(fileId)?.let(::fileRef) },
    )

    private fun fileRef(item: LibraryItem): FileRef {
        val (by, byId) = when (val owner = item.owner) {
            Owner.Host -> hub.passOf(hostKey).let { (it?.nick ?: "Host") to it?.id }
            is Owner.Visitor -> owner.nickname to owner.passId
        }
        return FileRef(
            id = item.id,
            name = item.file.name,
            label = item.label,
            kind = MediaKind.of(item.file.name, item.file.mime).id,
            by = by,
            byId = byId,
            auto = item.autoName,
        )
    }

    /** Si se pudo cargar una copia del chat: la del relevo o la propia al reactivar. */
    private val loaded: Boolean = options.restore?.let { hub.restore(it) } ?: false

    /** Si la copia del relevo se pudo cargar (R7-12): este móvil sirve, pero no es el host. */
    val restored: Boolean = loaded && !options.own

    /**
     * Pase con el que la app entra en su propio chat (`#pase=…`): el del host (al reactivar, el
     * mismo de antes, que viene en la copia) o, tras un relevo, uno normal (v2: quien hereda no
     * tiene los poderes del host).
     */
    val hostKey: String = if (restored) hub.memberKey(options.hostNick) else hub.hostKey(options.hostNick)

    /** Tras un relevo, el nickname del host de verdad; null si este móvil es el host. */
    val inheritedFrom: String? = if (restored) hub.ownerNick() ?: "?" else null

    init {
        // Tras un relevo mandan los ajustes del host, que vienen en la copia (v2). Al reactivar,
        // los de ahora: el host pudo cambiar el nombre mientras estaba parado.
        if (!restored) hub.setAllowRooms(options.allowRooms)
        if (loaded && options.own) hub.setServerName(options.serverName)
        // Tras un relevo la sala principal ya viene en la copia (de su host de antes). Al
        // reactivar también, salvo que se hubiera cerrado; entonces se crea de nuevo.
        if (!restored) hub.createHostRoom(MAIN_ROOM)
    }

    fun library(roomId: String): SharedLibrary? = libraries[roomId]

    /** Archivos del host en cada sala con biblioteca propia (sin la principal), para reactivar. */
    fun roomHostFiles(): Map<String, List<ServedFile>> = libraries
        .filter { it.value !== mainLibrary }
        .mapValues { (_, lib) -> lib.items.value.filter { it.owner == Owner.Host }.map { it.file } }
        .filterValues { it.isNotEmpty() }

    /** Salas de este servidor, las que entran en la copia (sin la #ayuda ni las del puente). */
    fun roomCount(): Int = hub.roomList().count { !it.help && it.origin == null }

    /** El interruptor de subidas de la app es el ajuste general: el de las salas sin uno propio (5b). */
    fun uploadsDefault(allowed: Boolean) = hub.setUploadsDefault(allowed)

    override fun open(send: (String) -> Boolean, close: () -> Unit): ChatConnection {
        val link = hub.open(send, close)
        return object : ChatConnection {
            override fun receive(text: String) = link.receive(text)

            override fun closed() = link.closed()
        }
    }

    fun shutdown() {
        hub.shutdown()
        libraries.values.filter { it !== mainLibrary }.forEach { it.clear() }
        libraries.clear()
        uploadDir?.let { File(it, ROOMS_DIR).deleteRecursively() }
    }

    companion object {
        /** La sala que crea el host al arrancar; su biblioteca es la de la sesión. */
        const val MAIN_ROOM = "general"
        private const val ROOMS_DIR = "salas"
    }
}
