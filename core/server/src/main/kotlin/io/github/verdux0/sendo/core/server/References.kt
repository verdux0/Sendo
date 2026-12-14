package io.github.verdux0.sendo.core.server

import java.io.IOException
import java.io.InputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Archivos compartidos por referencia desde otro móvil con la app (v2): el servidor solo sabe su
 * nombre, tamaño y tipo; los bytes siguen en el móvil de quien lo compartió y se los pide al
 * descargarlo. Si ese móvil se va, el archivo se queda en la lista, en gris, hasta que vuelva.
 *
 * Dos formas de mandarlo (la más rápida primero):
 * - **Directo:** quien descarga va al servidor pequeño del móvil que comparte, con un permiso de un
 *   solo enlace. En una Wi-Fi normal ahorra la mitad de pasos por el aire.
 * - **A través de este servidor:** el móvil que comparte lo envía aquí y se pasa a quien descarga
 *   sobre la marcha, sin guardarlo. Es el recurso si el directo no llega (Wi-Fi que aísla a los
 *   clientes) o no responde a tiempo.
 */
class References(
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    private val sharers = ConcurrentHashMap<String, Sharer>()

    /** El que comparte con id [id], creado si no existe. [nick] se actualiza siempre. */
    fun sharer(id: String, nick: String): Sharer =
        sharers.compute(id) { _, old -> (old ?: Sharer(id, nick, clock, ::ticket)).also { it.nick = nick } }!!

    fun find(id: String?): Sharer? = id?.let { sharers[it] }

    internal fun ticket(): String {
        val bytes = ByteArray(TICKET_BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        private const val TICKET_BYTES = 18

        /** Ids de quien comparte y de sus archivos: solo letras, números, `_` y `-`. */
        val ID = Regex("^[A-Za-z0-9_-]{8,64}$")
    }
}

/** Dónde escucha el servidor pequeño de quien comparte (modo directo). */
data class DirectAddress(val ip: String, val port: Int)

/**
 * Un móvil que comparte referencias. Está presente mientras tiene una espera abierta (`/ref/…/wait`)
 * o la cerró hace menos de [GRACE_MILLIS]; deja de estarlo al despedirse o al no volver a preguntar.
 */
class Sharer internal constructor(
    val id: String,
    @Volatile var nick: String,
    private val clock: () -> Long,
    private val newTicket: () -> String,
) {
    @Volatile
    var direct: DirectAddress? = null

    @Volatile
    private var lastSeen: Long = clock()

    @Volatile
    private var left = false

    private val waiting = AtomicInteger(0)
    private val commands = Channel<String>(Channel.UNLIMITED)
    private val pushes = ConcurrentHashMap<String, Push>()
    private val opens = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val thumbs = ConcurrentHashMap<String, ByteArray>()

    val present: Boolean
        get() = !left && (waiting.get() > 0 || clock() - lastSeen < GRACE_MILLIS)

    /** Ha vuelto a compartir: vuelve a estar presente. */
    fun seen() {
        left = false
        lastSeen = clock()
    }

    /** Se ha despedido (dejó de compartir o salió del servidor). */
    fun leave() {
        left = true
    }

    /**
     * La espera larga de su app: devuelve las órdenes pendientes en cuanto hay alguna, o una
     * lista vacía a los [waitMillis]. Mientras espera, cuenta como presente.
     */
    suspend fun nextCommands(waitMillis: Long = WAIT_MILLIS): List<String> {
        left = false
        waiting.incrementAndGet()
        lastSeen = clock()
        try {
            val first = withTimeoutOrNull(waitMillis) { commands.receive() } ?: return emptyList()
            val all = mutableListOf(first)
            while (true) all += commands.tryReceive().getOrNull() ?: break
            return all
        } finally {
            lastSeen = clock()
            waiting.decrementAndGet()
        }
    }

    fun thumbnail(fileId: String): ByteArray? = thumbs[fileId]

    fun setThumbnail(fileId: String, jpeg: ByteArray) {
        if (thumbs.size < MAX_THUMBS || thumbs.containsKey(fileId)) thumbs[fileId] = jpeg
    }

    /**
     * Modo directo: avisa a su app de que abra un enlace de un solo uso para [fileId] y espera a que
     * diga que está listo. Devuelve la dirección del archivo, o null si no hay directo o no contesta.
     */
    suspend fun openDirect(fileId: String, inline: Boolean, waitMillis: Long = OPEN_WAIT_MILLIS): String? {
        val address = direct ?: return null
        if (!present) return null
        val ticket = newTicket()
        val ready = CompletableDeferred<Unit>()
        opens[ticket] = ready
        try {
            commands.trySend("{\"op\":\"open\",\"t\":\"$ticket\",\"f\":\"$fileId\"}")
            withTimeoutOrNull(waitMillis) { ready.await() } ?: return null
        } finally {
            opens.remove(ticket)
        }
        return "http://${address.ip}:${address.port}/r/$ticket" + if (inline) "?inline=1" else ""
    }

    /** Su app confirma que el enlace de un solo uso [ticket] ya vale. */
    fun opened(ticket: String): Boolean = opens[ticket]?.complete(Unit) != null

    /**
     * A través del servidor: el flujo de [fileId] desde [offset]. No bloquea hasta la primera
     * lectura (que ya ocurre en un hilo de E/S): entonces avisa a su app y espera a que lo envíe.
     */
    fun relay(fileId: String, offset: Long): InputStream = RelayStream(this, fileId, offset)

    internal fun startPush(fileId: String, offset: Long): Push {
        val ticket = newTicket()
        val push = Push(ticket)
        pushes[ticket] = push
        commands.trySend("{\"op\":\"push\",\"t\":\"$ticket\",\"f\":\"$fileId\",\"o\":$offset}")
        return push
    }

    internal fun endPush(push: Push) {
        pushes.remove(push.ticket)
        push.done.complete(Unit)
    }

    /**
     * Llega el cuerpo de un envío pedido con [ticket]: se entrega a quien descarga y se espera a
     * que termine de leerlo. False si nadie lo pidió.
     */
    suspend fun deliver(ticket: String, body: InputStream): Boolean {
        val push = pushes[ticket] ?: return false
        if (!push.body.complete(body)) return false
        push.done.await()
        return true
    }

    internal class Push(val ticket: String) {
        val body = CompletableDeferred<InputStream>()
        val done = CompletableDeferred<Unit>()
    }

    companion object {
        const val WAIT_MILLIS = 25_000L
        const val GRACE_MILLIS = 12_000L
        const val OPEN_WAIT_MILLIS = 4_000L
        const val PUSH_WAIT_MILLIS = 15_000L
        private const val MAX_THUMBS = 500
    }
}

/** El flujo de un envío a través del servidor; pide el archivo en la primera lectura. */
private class RelayStream(private val sharer: Sharer, private val fileId: String, private val offset: Long) :
    InputStream() {
    private var push: Sharer.Push? = null
    private var input: InputStream? = null
    private var closed = false

    private fun source(): InputStream {
        input?.let { return it }
        if (closed) throw IOException("cerrado")
        if (!sharer.present) throw IOException("${sharer.nick} se ha ido")
        val p = sharer.startPush(fileId, offset)
        push = p
        val body = runBlocking { withTimeoutOrNull(Sharer.PUSH_WAIT_MILLIS) { p.body.await() } }
        if (body == null) {
            sharer.endPush(p)
            throw IOException("${sharer.nick} no ha enviado el archivo")
        }
        input = body
        return body
    }

    override fun read(): Int = source().read()

    override fun read(b: ByteArray, off: Int, len: Int): Int = source().read(b, off, len)

    override fun close() {
        if (closed) return
        closed = true
        push?.let { sharer.endPush(it) }
    }
}

/** Archivo de otro móvil, compartido por referencia (v2). [fileId] es el id que le dio su app. */
class RemoteFile(
    override val name: String,
    override val size: Long?,
    override val mime: String,
    val sharer: Sharer,
    val fileId: String,
) : ServedFile {
    override fun openAt(offset: Long): InputStream = sharer.relay(fileId, offset)
}
