package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.InterfaceResolver
import io.github.verdux0.sendo.core.server.DirectFileServer
import io.github.verdux0.sendo.core.server.ServedFile
import java.io.FileNotFoundException
import java.io.IOException
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Un archivo que esta app comparte por referencia en una sala ([room] vacía: la principal). */
data class SharedRef(val fileId: String, val room: String, val file: ServedFile)

/** Cómo va lo que esta app comparte por referencia. */
data class ReferenceState(
    val files: Int = 0,
    /** El servidor contesta (si no, para los demás estos archivos están en gris). */
    val connected: Boolean = false,
    /** Quien descarga viene directo a este móvil (si no, todo pasa por el servidor). */
    val direct: Boolean = false,
)

/**
 * La app de quien comparte por referencia (v2): anuncia sus archivos al servidor [base] (`http://ip:puerto`)
 * con el enlace [token], se queda esperando órdenes y, cuando alguien descarga, abre un enlace directo
 * de un solo uso en su servidor pequeño o envía el archivo a través del servidor. Los bytes no salen
 * del móvil hasta que alguien los pide. [run] dura lo que dure el compartir; al cancelarse, se despide.
 */
class ReferenceClient(
    val base: String,
    val token: String,
    private val ownerId: String,
    private val nick: () -> String,
    /** La clave del pase del chat, si la página la dio: así lo compartido es de ese pase (v2). */
    private val pass: () -> String? = { null },
    private val thumbnail: suspend (ServedFile) -> ByteArray?,
    private val direct: DirectFileServer? = DirectFileServer(),
    /** Solo para pruebas: la IP del modo directo. Por defecto, la de la ruta hacia el servidor. */
    private val localIp: (suspend () -> Inet4Address?)? = null,
) {
    private val files = ConcurrentHashMap<String, SharedRef>()
    private val registerLock = Mutex()
    private val _state = MutableStateFlow(ReferenceState())
    val state: StateFlow<ReferenceState> = _state.asStateFlow()

    @Volatile
    private var directPort: Int? = null

    @Volatile
    private var directIp: String? = null

    /** Añade archivos y los anuncia en cuanto se pueda. */
    suspend fun share(refs: List<SharedRef>) {
        refs.forEach { files[it.fileId] = it }
        _state.update { it.copy(files = files.size) }
        attempt { register(refs) }
    }

    /** Compartir hasta que se cancele; luego se despide para que sus archivos pasen a gris en el acto. */
    suspend fun run(): Unit = coroutineScope {
        try {
            startDirect()
            attempt { register(files.values.toList()) }
            while (true) {
                val orders = try {
                    waitForOrders()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: FileNotFoundException) {
                    // El servidor no sabe quién es (relevo o reinicio): se vuelve a anunciar.
                    _state.update { it.copy(connected = false) }
                    attempt { register(files.values.toList()) }
                    delay(RETRY_MILLIS)
                    continue
                } catch (_: IOException) {
                    _state.update { it.copy(connected = false) }
                    delay(RETRY_MILLIS)
                    // Puede que haya cambiado la IP de este móvil: se anuncia otra vez.
                    attempt { register(files.values.toList()) }
                    continue
                }
                _state.update { it.copy(connected = true) }
                orders.forEach { order -> launch(Dispatchers.IO) { runCatching { handle(order) } } }
            }
        } finally {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                runCatching { post("/ref/$token/bye?o=$ownerId", null) }
                runCatching { direct?.stop() }
            }
        }
    }

    private suspend fun startDirect() {
        val server = direct ?: return
        val ip = (localIp?.invoke() ?: localIpTowards()) ?: return
        runCatching { server.start(ip) }.onSuccess {
            directPort = it
            directIp = ip.hostAddress
        }
    }

    /** La IP de este móvil por la que llega al servidor (sin mandar nada: solo se elige la ruta). */
    private suspend fun localIpTowards(): Inet4Address? = withContext(Dispatchers.IO) {
        runCatching {
            val uri = URI(base)
            DatagramSocket().use { socket ->
                socket.connect(InetAddress.getByName(uri.host), uri.port.takeIf { it > 0 } ?: DEFAULT_PORT)
                (socket.localAddress as? Inet4Address)?.takeIf { InterfaceResolver.isPrivate(it) }
            }
        }.getOrNull()
    }

    private suspend fun register(refs: List<SharedRef>) = registerLock.withLock {
        if (refs.isEmpty()) return@withLock
        withContext(Dispatchers.IO) { announce(refs) }
    }

    private suspend fun announce(refs: List<SharedRef>) {
        val ip = directIp
        val port = directPort
        refs.groupBy { it.room }.forEach { (room, list) ->
            val body = list.joinToString("\n") { r ->
                listOf(r.fileId, r.file.size?.toString().orEmpty(), r.file.mime, clean(r.file.name)).joinToString("\t")
            }
            val query = StringBuilder("o=").append(ownerId).append("&nick=").append(enc(nick()))
            if (room.isNotEmpty()) query.append("&sala=").append(enc(room))
            if (ip != null && port != null) query.append("&ip=").append(ip).append("&port=").append(port)
            val answer = post("/ref/$token?$query", body.toByteArray(Charsets.UTF_8), pass())
            _state.update { it.copy(connected = true, direct = answer.contains("\"direct\":true")) }
            list.forEach { r ->
                thumbnail(r.file)?.let { jpeg ->
                    runCatching { post("/ref/$token/thumb?o=$ownerId&f=${r.fileId}", jpeg) }
                }
            }
        }
    }

    private fun handle(order: Order) {
        val ref = files[order.fileId] ?: return
        when (order.op) {
            "open" -> {
                direct?.allow(order.ticket, ref.file) ?: return
                post("/ref/$token/ok/${order.ticket}?o=$ownerId", null)
            }

            "push" -> push(order.ticket, ref.file, order.offset)
        }
    }

    /** Envía el archivo a través del servidor, desde [offset], sin pasar por memoria entero. */
    private fun push(ticket: String, file: ServedFile, offset: Long) {
        val conn = open("/ref/$token/push/$ticket?o=$ownerId", "POST")
        try {
            conn.doOutput = true
            val size = file.size
            if (size != null) conn.setFixedLengthStreamingMode(size - offset) else conn.setChunkedStreamingMode(BUFFER)
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            file.openAt(offset).use { input ->
                conn.outputStream.use { out ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun waitForOrders(): List<Order> = withContext(Dispatchers.IO) {
        val conn = open("/ref/$token/wait?o=$ownerId", "GET")
        conn.readTimeout = WAIT_READ_MILLIS
        try {
            val text = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            parseOrders(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun post(path: String, body: ByteArray?, pass: String? = null): String {
        val conn = open(path, "POST")
        try {
            pass?.let { conn.setRequestProperty(PASS_HEADER, it) }
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(body?.size ?: 0)
            conn.outputStream.use { out -> body?.let(out::write) }
            if (conn.responseCode >= HttpURLConnection.HTTP_BAD_REQUEST) {
                if (conn.responseCode == HttpURLConnection.HTTP_NOT_FOUND) throw FileNotFoundException(path)
                throw IOException("HTTP ${conn.responseCode}")
            }
            return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(path: String, method: String): HttpURLConnection =
        (URI(base + path).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_MILLIS
            readTimeout = READ_MILLIS
            useCaches = false
        }

    internal data class Order(val op: String, val ticket: String, val fileId: String, val offset: Long)

    companion object {
        private const val BUFFER = 256 * 1024
        private const val CONNECT_MILLIS = 4_000
        private const val READ_MILLIS = 20_000
        private const val WAIT_READ_MILLIS = 40_000
        private const val RETRY_MILLIS = 2_000L
        private const val PASS_HEADER = "X-Sendo-Pase"
        private const val DEFAULT_PORT = 80

        private fun enc(text: String) = URLEncoder.encode(text, "UTF-8")

        /** Sin tabuladores ni saltos de línea: rompen la lista. */
        private fun clean(name: String) = name.replace(Regex("[\\t\\r\\n]"), " ")

        internal fun parseOrders(text: String): List<Order> = runCatching {
            Json.parseToJsonElement(text).jsonArray.mapNotNull { el ->
                val o = el.jsonObject
                val op = o["op"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val ticket = o["t"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val fileId = o["f"]?.jsonPrimitive?.content ?: return@mapNotNull null
                Order(op, ticket, fileId, o["o"]?.jsonPrimitive?.longOrNull ?: 0L)
            }
        }.getOrDefault(emptyList())
    }
}
