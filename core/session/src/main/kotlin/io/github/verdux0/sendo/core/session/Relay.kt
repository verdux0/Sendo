package io.github.verdux0.sendo.core.session

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/*
 * Relevo (R7-12), solo en la red del local: el servidor sigue mientras quede alguien con la app.
 *
 * - Cada app que está de visita se apunta al servidor como sucesora (`POST /relevo/{token}`), cada
 *   pocos segundos. El orden es el de llegada.
 * - El servidor le contesta su puesto, la lista de sucesores y una copia del chat (pases, salas,
 *   roles e historial reciente; nunca archivos). La lista también va a las páginas.
 * - Si el anfitrión pulsa «Detener», avisa y el primero arranca un servidor con la copia y el mismo
 *   token. Solo esa señal dispara el relevo (v2): si el anfitrión se cae sin avisar, nadie se
 *   proclama anfitrión. Antes bastaban unos fallos seguidos, y una Wi-Fi saturada o dormida hacía
 *   que un visitante tomara el relevo con el anfitrión aún en marcha (dos servidores a la vez).
 * - Las páginas prueban las direcciones de la lista y entran con su pase de siempre.
 */

/** Lo que necesita una app para tomar el relevo: token, copia del chat y quién va después. */
data class Takeover(
    val token: String,
    val snapshot: String?,
    val name: String,
    val since: Long,
    /** IP de los sucesores que van detrás de este móvil, en orden. */
    val next: List<String>,
)

/** Lado del anfitrión: quién se ha apuntado, en qué orden y si ya se está cediendo el sitio. */
internal class RelayDesk(private val clock: () -> Long) {
    private class Follower(val id: String, val ip: String, val order: Long) {
        var last = 0L
        var sawHandoff = false
    }

    private val lock = Any()
    private val followers = LinkedHashMap<String, Follower>()

    /** Puesto que heredan las IP que ya iban en la lista del servidor anterior. */
    private val seeded = HashMap<String, Long>()
    private var nextOrder = SEED_ORDERS

    @Volatile
    var handoff = false
        private set

    /** Tras un relevo: los que iban detrás conservan su orden de llegada. */
    fun seed(ips: List<String>) = synchronized(lock) {
        ips.forEachIndexed { i, ip -> seeded.putIfAbsent(ip, i.toLong()) }
    }

    /** Apunta (o renueva) a un sucesor. Devuelve su puesto, desde 1. */
    fun register(id: String, ip: String): Int = synchronized(lock) {
        val now = clock()
        val known = followers[id]?.takeIf { it.ip == ip }
        val follower = known ?: Follower(id, ip, seeded.remove(ip) ?: nextOrder++).also {
            // Un móvil que vuelve con otra IP, o la misma IP con otro id, ocupa un solo puesto.
            followers.values.removeAll { f -> f.ip == ip || f.id == id }
            followers[id] = it
        }
        follower.last = now
        if (handoff) follower.sawHandoff = true
        fresh().indexOf(follower) + 1
    }

    /** IP de los sucesores vivos, por orden de llegada. */
    fun hosts(): List<String> = synchronized(lock) { fresh().map { it.ip } }

    fun hasFollowers(): Boolean = synchronized(lock) { fresh().isNotEmpty() }

    /** Empieza a ceder el sitio: el próximo aviso de cada sucesor lo sabrá. */
    fun startHandoff() {
        handoff = true
    }

    /** Si el primer sucesor ya sabe que tiene que tomar el relevo. */
    fun firstKnows(): Boolean = synchronized(lock) { fresh().firstOrNull()?.sawHandoff == true }

    private fun fresh(): List<Follower> {
        val now = clock()
        followers.values.removeAll { now - it.last > FRESH_MILLIS }
        return followers.values.sortedBy { it.order }
    }

    companion object {
        /** Un sucesor que no se apunta en este rato ya no cuenta (se fue o perdió la red). */
        const val FRESH_MILLIS = 10_000L
        private const val SEED_ORDERS = 1_000L
    }
}

/** El formato de `POST /relevo/{token}`. */
internal object RelayWire {
    private val ID = Regex("^[A-Za-z0-9_-]{8,64}$")

    data class Request(val id: String, val nick: String, val hash: String?)

    fun request(id: String, nick: String, hash: String?): String = buildJsonObject {
        put("id", id)
        put("nick", nick)
        hash?.let { put("h", it) }
    }.toString()

    fun parseRequest(body: String): Request? {
        val o = obj(body) ?: return null
        val id = o.str("id")?.takeIf { ID.matches(it) } ?: return null
        val nick = o.str("nick")?.takeIf { it.isNotBlank() && it.length <= NICK_MAX } ?: return null
        return Request(id, nick, o.str("h"))
    }

    data class Answer(
        val rank: Int,
        val handoff: Boolean,
        val hosts: List<String>,
        val since: Long,
        val name: String,
        val hash: String?,
        val snapshot: String?,
    )

    fun answer(a: Answer): String = buildJsonObject {
        put("rank", a.rank)
        put("handoff", a.handoff)
        putJsonArray("hosts") { a.hosts.forEach { add(JsonPrimitive(it)) } }
        put("since", a.since)
        put("name", a.name)
        a.hash?.let { put("h", it) }
        a.snapshot?.let { put("snap", it) }
    }.toString()

    fun parseAnswer(body: String): Answer? {
        val o = obj(body) ?: return null
        val hosts = runCatching { o["hosts"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } }
            .getOrNull().orEmpty().filter { IPV4.matches(it) }
        return Answer(
            rank = o.str("rank")?.toIntOrNull() ?: return null,
            handoff = o.str("handoff") == "true",
            hosts = hosts,
            since = o.str("since")?.toLongOrNull() ?: 0L,
            name = o.str("name").orEmpty(),
            hash = o.str("h"),
            snapshot = o.str("snap"),
        )
    }

    /** Huella corta de la copia: si no cambió, no se vuelve a mandar. */
    fun hash(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.copyOf(HASH_BYTES))
    }

    private fun obj(body: String): JsonObject? = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()

    private fun JsonObject.str(name: String): String? = runCatching {
        get(name)?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    private const val NICK_MAX = 40
    private const val HASH_BYTES = 12
    val IPV4 = Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$")
}

/** A quién se cedió el sitio al pulsar «Detener» (R7-12), para entrar ahí como uno más. */
data class Handoff(val ip: String, val token: String, val passKey: String?)

/** Busca el servidor que tomó el relevo. */
object RelayProbe {
    private val PORTS = listOf(8080, 8081, 8082)

    /** «http://ip:puerto» del servidor con este [token] en [ip], si ya responde; si no, null. */
    fun serverAt(ip: String, token: String, http: RelayHttp = RelayHttp.Default): String? {
        if (ip.isEmpty() || token.isEmpty()) return null
        val wanted = "\"p\":\"/s/$token\""
        return PORTS.firstNotNullOfOrNull { port ->
            val url = "http://$ip:$port"
            http.beacon("$url/sendo")?.takeIf { it.contains(wanted) }?.let { url }
        }
    }
}

/** Las peticiones HTTP del sucesor, aparte para poder probarlo sin red. */
interface RelayHttp {
    sealed interface Reply {
        data class Ok(val body: String) : Reply

        /** El servidor responde, pero sin relevo (otro modo de red, o ya no existe ese enlace). */
        data object NotFound : Reply

        data object Failed : Reply
    }

    fun post(url: String, body: String): Reply

    /** `GET /sendo` de otro servidor: su texto, o null si no responde. */
    fun beacon(url: String): String?

    /** Peticiones de verdad, solo por la red local y con tiempos cortos. */
    object Default : RelayHttp {
        override fun post(url: String, body: String): Reply = runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = TIMEOUT_MILLIS
                c.readTimeout = TIMEOUT_MILLIS
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                when (c.responseCode) {
                    HttpURLConnection.HTTP_OK -> Reply.Ok(
                        read(c.inputStream, ANSWER_MAX) ?: return@runCatching Reply.Failed,
                    )

                    HttpURLConnection.HTTP_NOT_FOUND -> Reply.NotFound

                    else -> Reply.Failed
                }
            } finally {
                c.disconnect()
            }
        }.getOrDefault(Reply.Failed)

        override fun beacon(url: String): String? = runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = BEACON_TIMEOUT_MILLIS
                c.readTimeout = BEACON_TIMEOUT_MILLIS
                if (c.responseCode == HttpURLConnection.HTTP_OK) read(c.inputStream, BEACON_MAX) else null
            } finally {
                c.disconnect()
            }
        }.getOrNull()

        private fun read(input: java.io.InputStream, max: Int): String? = input.use { s ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > max) return null
            }
            out.toString(Charsets.UTF_8.name())
        }

        private const val TIMEOUT_MILLIS = 2_500
        private const val BEACON_TIMEOUT_MILLIS = 800
        private const val ANSWER_MAX = 4 * 1024 * 1024
        private const val BEACON_MAX = 1024
        private const val BUFFER = 8 * 1024
    }
}

/**
 * Lado del sucesor: mientras la app está de visita en un servidor de la red del local, se apunta
 * para el relevo y guarda la última copia del chat. [run] termina con lo necesario para tomar el
 * relevo, o con null si ese servidor no tiene relevo (un punto Wi-Fi, o una versión antigua).
 */
class RelayFollower(
    link: String,
    private val nick: String,
    private val http: RelayHttp = RelayHttp.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    random: SecureRandom = SecureRandom(),
) {
    private val token: String = TOKEN.find(link)?.groupValues?.get(1) ?: ""
    private var base: String = origin(link)
    private val id: String = ByteArray(ID_BYTES).also(random::nextBytes)
        .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    suspend fun run(): Takeover? {
        if (token.isEmpty() || base.isEmpty()) return null
        var last: RelayWire.Answer? = null
        var snapshot: String? = null
        var hash: String? = null
        var fails = 0
        var downSince: Long? = null
        var handoff = false
        while (true) {
            when (val reply = http.post("$base/relevo/$token", RelayWire.request(id, nick, hash))) {
                is RelayHttp.Reply.Ok -> {
                    val a = RelayWire.parseAnswer(reply.body)
                    if (a == null) {
                        fails++
                    } else {
                        fails = 0
                        downSince = null
                        last = a
                        if (a.snapshot != null) {
                            snapshot = a.snapshot
                            hash = a.hash
                        }
                        handoff = a.handoff
                    }
                }

                RelayHttp.Reply.NotFound -> if (last == null) return null else fails++

                RelayHttp.Reply.Failed -> fails++
            }
            val known = last
            if (known != null && known.rank >= 1 && (handoff || fails >= FAILS)) {
                // ¿Ya tomó el relevo alguien que iba antes? Entonces se le sigue a él (también si
                // este móvil no llegó a oír la señal: seguir a otro no es proclamarse anfitrión).
                val before = known.hosts.take(known.rank - 1)
                val moved = before.firstNotNullOfOrNull(::serverAt)
                if (moved != null) {
                    base = moved
                    last = known.copy(rank = 0)
                    handoff = false
                    fails = 0
                    downSince = null
                } else if (handoff) {
                    // Solo con la señal del anfitrión; cada puesto espera a los de delante.
                    val now = clock()
                    val since = downSince ?: now.also { downSince = it }
                    val wait = (known.rank - 1) * RANK_WAIT_MILLIS
                    if (now - since >= wait) {
                        return Takeover(
                            token = token,
                            snapshot = snapshot,
                            name = known.name,
                            since = known.since,
                            next = known.hosts.drop(known.rank),
                        )
                    }
                }
            }
            delay(if (handoff) FAST_POLL_MILLIS else POLL_MILLIS)
        }
    }

    private fun serverAt(ip: String): String? = RelayProbe.serverAt(ip, token, http)

    companion object {
        const val POLL_MILLIS = 2_000L
        private const val FAST_POLL_MILLIS = 500L

        /** Peticiones fallidas seguidas para buscar si otro sucesor ya tomó el relevo (unos 6 s). */
        const val FAILS = 3

        /** Cuánto más espera cada puesto antes de tomar el relevo, si los de delante no lo hacen. */
        const val RANK_WAIT_MILLIS = 8_000L
        private const val ID_BYTES = 16
        private val TOKEN = Regex("/s/([A-Za-z0-9_-]{4,128})")

        private fun origin(link: String): String = runCatching {
            val u = URI(link)
            if (u.scheme != "http" || u.host == null) "" else "http://${u.host}:${u.port}"
        }.getOrDefault("")
    }
}
