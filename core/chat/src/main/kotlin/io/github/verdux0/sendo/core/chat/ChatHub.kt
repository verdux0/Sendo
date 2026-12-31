package io.github.verdux0.sendo.core.chat

import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Límites del chat. Los valores por defecto sobran para una fiesta y frenan abusos. */
data class ChatLimits(
    val maxText: Int = 400,
    val maxPasses: Int = 2_000,
    val maxRooms: Int = 40,
    val maxRoomsPerPass: Int = 5,
    val defaultCapacity: Int = 50,
    val maxCapacity: Int = 200,
    val maxTopic: Int = 120,
    /** Mensajes seguidos que se permiten antes de frenar, y cuántos se recuperan por segundo. */
    val burst: Int = 6,
    val refillPerSecond: Double = 1.0,
    /** Mensajes que recuerda cada sala para quien entra después. Solo en memoria. */
    val historyPerRoom: Int = 100,
)

/** Avisos para la sesión: cada sala tiene su biblioteca y todo cuenta como actividad. */
interface ChatListener {
    fun roomCreated(roomId: String) {}

    fun roomClosed(roomId: String) {}

    fun uploadsChanged(roomId: String, allowed: Boolean) {}

    fun activity() {}

    object None : ChatListener
}

/** Una conexión WebSocket abierta. El servidor le pasa lo que llega y avisa al cerrarse. */
interface ChatLink {
    fun receive(text: String)

    fun closed()
}

/**
 * El chat de un servidor (C5-02): pases, salas, roles y moderación, todo en memoria.
 *
 * - Nada se escribe en disco ni se guarda la IP de nadie: el hub ni siquiera la conoce.
 * - Historial corto en memoria: cada sala recuerda sus últimos mensajes para quien entra después.
 *   Se pierde al cerrar la sala o al detener Sendo; nunca va a disco.
 * - Cada uno es host de lo que crea: el host de una sala la administra; el host del servidor
 *   no puede tocar las salas de otros.
 *
 * Todas las operaciones van bajo un mismo cerrojo; [ChatLink.receive] se puede llamar desde
 * cualquier hilo. `send` no debe bloquear: devuelve false si la conexión va tan lenta que ya no
 * cabe nada, y entonces se cierra.
 */
class ChatHub(
    serverName: String = DEFAULT_SERVER_NAME,
    private val limits: ChatLimits = ChatLimits(),
    private val listener: ChatListener = ChatListener.None,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    /** Busca un archivo en la biblioteca de una sala, para las citas `{f:id}` (v2). */
    private val files: (roomId: String, fileId: String) -> FileRef? = { _, _ -> null },
) {
    private class Pass(val id: String, val key: String, var nick: String, var serverOwner: Boolean) {
        var color: String = Names.defaultColor(nick)

        /** Frase corta sobre sí misma, bajo su nombre en la lista; vacía si no tiene. */
        var me: String = ""
    }

    private class Room(
        val id: String,
        var topic: String,
        val ownerPassId: String?,
        var capacity: Int,
        val help: Boolean,
    ) {
        /**
         * Ajuste de subidas propio de la sala, o null si usa el general del servidor (5b: el de la
         * sala manda sobre el general, para abrir y para cerrar).
         */
        var ownUploads: Boolean? = null
        val mods = mutableSetOf<String>()
        val banned = mutableSetOf<String>()
        val history = ArrayDeque<Said>()
        var private = false
        var invite: String? = null

        /** Pases que ya entraron en la sala privada: vuelven sin código. */
        val admitted = mutableSetOf<String>()

        /** Enlazada por el puente con las salas del mismo nombre de otras redes (C5-09). */
        var bridged = false

        /**
         * Sala de otro servidor unido (5b): llega por el puente y se va con él. Null si es de aquí.
         * No tiene host en esta red ni subidas, y no entra en la copia del relevo.
         */
        var origin: Origin? = null
    }

    /** De qué servidor unido es una sala y quién la creó allí (5b). */
    private class Origin(val bridgeId: Long, val server: String, val creator: String?)

    /** Otro servidor unido por el puente. Solo intercambia mensajes de salas enlazadas. */
    private inner class Bridge(val id: Long, val send: (String) -> Boolean, val close: () -> Unit) : ChatLink {
        var server: String? = null
        var open = true
        val bucket = TokenBucket(BRIDGE_BURST, BRIDGE_REFILL, clock)

        /** La última lista de salas compartidas que se le mandó, para no repetirla. */
        var announced: String? = null

        override fun receive(text: String) = synchronized(lock) { bridgeReceive(this, text) }

        override fun closed() = synchronized(lock) {
            open = false
            bridges.remove(id)
            // 5b: al separarse, las salas del otro se van; lo que dijeron en las nuestras se queda.
            rooms.values.filter { it.origin?.bridgeId == id }.forEach(::closeRoom)
            Unit
        }
    }

    private val bridges = linkedMapOf<Long, Bridge>()
    private var nextBridgeId = 1L

    /** Ids de mensajes ya vistos por el puente, para no repetirlos si la red tiene un ciclo. */
    private val seen = LinkedHashSet<String>()

    private inner class Conn(val id: Long, val send: (String) -> Boolean, val close: () -> Unit) : ChatLink {
        var pass: Pass? = null
        val rooms = linkedSetOf<String>()

        /** Mensajes de chat: [ChatLimits.burst] seguidos y luego [ChatLimits.refillPerSecond] por segundo. */
        val talk = TokenBucket(limits.burst, limits.refillPerSecond, clock)

        /** Entrar, salir y presentarse: más holgado (al volver se reentra en todas las salas). */
        val control = TokenBucket(CONTROL_BURST, CONTROL_REFILL, clock)

        /** Pases nuevos creados desde esta conexión: uno normal, alguno más al cambiar de nick. */
        var created = 0
        var open = true

        override fun receive(text: String) = synchronized(lock) { handle(this, text) }

        override fun closed() = synchronized(lock) { drop(this) }
    }

    private val lock = Any()
    private var nextConnId = 1L
    private val conns = linkedMapOf<Long, Conn>()
    private val passesByKey = HashMap<String, Pass>()
    private val passesByNick = HashMap<String, Pass>()
    private val rooms = linkedMapOf<String, Room>()

    private var serverName = Names.cleanLine(serverName, Names.SERVER_MAX).ifEmpty { DEFAULT_SERVER_NAME }
    private var allowRooms = true
    private var helpHidden = false

    /** Ajuste general de subidas del servidor (lo pone su host en la app): el de las salas sin uno propio. */
    private var uploadsDefault = false

    init {
        rooms[HelpBot.ROOM] = Room(HelpBot.ROOM, "Ayuda de Sendo", null, limits.maxCapacity * 10, help = true)
    }

    // ---------------------------------------------------------------- API para el servidor y la app

    /** Una conexión nueva. Hasta que mande `hello` no puede hacer nada. */
    fun open(send: (String) -> Boolean, close: () -> Unit): ChatLink = synchronized(lock) {
        val conn = Conn(nextConnId++, send, close)
        conns[conn.id] = conn
        conn
    }

    /**
     * Pase del host del servidor, para que la app entre en su propio chat con `#pase=…`.
     * Si el nickname está cogido se le añade un número, como a cualquiera.
     */
    fun hostKey(nick: String): String = synchronized(lock) {
        passesByKey.values.firstOrNull { it.serverOwner }?.let { return it.key }
        val clean = Names.cleanNick(nick) ?: DEFAULT_HOST_NICK
        newPass(clean, serverOwner = true).key
    }

    /**
     * Pase normal (sin poderes) de [nick] para quien sirve tras un relevo (v2): el suyo de antes si
     * ya estaba en la copia; si no, uno nuevo.
     */
    fun memberKey(nick: String): String = synchronized(lock) {
        val clean = Names.cleanNick(nick) ?: DEFAULT_HOST_NICK
        passesByNick[Names.key(clean)]?.takeIf { !it.serverOwner }?.let { return it.key }
        newPass(clean, serverOwner = false).key
    }

    /** El pase con esa clave (v2): de quién es una subida desde la galería. */
    fun passOf(key: String): PassInfo? = synchronized(lock) { passesByKey[key]?.let { PassInfo(it.id, it.nick) } }

    /** El pase con ese nickname (v2). */
    fun passNamed(nick: String): PassInfo? =
        synchronized(lock) { passesByNick[Names.key(nick)]?.let { PassInfo(it.id, it.nick) } }

    /** Nickname del host del servidor, o null si no hay (para decir de quién es lo que se sirve). */
    fun ownerNick(): String? = synchronized(lock) { passesByKey.values.firstOrNull { it.serverOwner }?.nick }

    /**
     * Crea una sala a nombre del host del servidor (la sala inicial). Devuelve su id o null si
     * el nombre no vale o ya existe.
     */
    fun createHostRoom(name: String): String? = synchronized(lock) {
        val owner = passesByKey.values.firstOrNull { it.serverOwner } ?: return null
        val id = Names.roomId(name) ?: return null
        if (id in rooms) return null
        rooms[id] = Room(id, "", owner.id, limits.defaultCapacity, help = false).also { it.bridged = true }
        listener.roomCreated(id)
        broadcastRooms()
        id
    }

    /**
     * Une otro servidor por el puente (C5-09). [send] no debe bloquear; lo que llega se pasa a
     * [ChatLink.receive]. Hay que mandar antes [bridgeHello] al otro lado.
     */
    fun attachBridge(send: (String) -> Boolean, close: () -> Unit): ChatLink = synchronized(lock) {
        Bridge(nextBridgeId++, send, close).also { bridges[it.id] = it }
    }

    fun bridgeHello(): String = synchronized(lock) { Out.bridgeHello(serverName) }

    /** Servidores unidos ahora mismo por el puente. */
    fun bridgeCount(): Int = synchronized(lock) { bridges.values.count { it.server != null } }

    fun setServerName(name: String) = synchronized(lock) {
        serverName = Names.cleanLine(name, Names.SERVER_MAX).ifEmpty { DEFAULT_SERVER_NAME }
        broadcastRooms()
    }

    /**
     * Esconde la #ayuda de la lista cuando otro servidor más antiguo de la red la tiene (C5-18):
     * una sola #ayuda por red. La página enlaza entonces a la del otro servidor.
     */
    fun setHelpHidden(hidden: Boolean) = synchronized(lock) {
        if (helpHidden == hidden) return@synchronized
        helpHidden = hidden
        broadcastRooms()
    }

    /** Interruptor del host del servidor: si los demás pueden crear salas. */
    fun setAllowRooms(allowed: Boolean) = synchronized(lock) {
        allowRooms = allowed
        broadcastRooms()
    }

    /** Si la sala admite subidas: su ajuste propio (`/subidas`) o, si no tiene, el general. */
    fun uploadsAllowed(roomId: String?): Boolean = synchronized(lock) { rooms[roomId]?.let(::uploadsOf) == true }

    /**
     * Ajuste general de subidas del servidor (5b): vale para todas las salas sin ajuste propio.
     * Cada sala que cambia lo avisa a su biblioteca y a quien esté dentro.
     */
    fun setUploadsDefault(allowed: Boolean): Unit = synchronized(lock) {
        if (uploadsDefault == allowed) return
        uploadsDefault = allowed
        rooms.values.filter { !it.help && it.origin == null && it.ownUploads == null }.forEach { room ->
            listener.uploadsChanged(room.id, allowed)
            broadcast(room, Out.notice(room.id, uploadsNotice(room)))
        }
        broadcastRooms()
    }

    fun uploadsDefault(): Boolean = synchronized(lock) { uploadsDefault }

    fun roomIds(): List<String> = synchronized(lock) { rooms.keys.toList() }

    fun roomList(): List<RoomInfo> = synchronized(lock) { rooms.values.map(::info) }

    /** Personas distintas conectadas ahora mismo. */
    fun onlineCount(): Int = synchronized(lock) { conns.values.mapNotNull { it.pass?.id }.toSet().size }

    /** Si [nick] está conectado ahora mismo (para aceptar a un sucesor del relevo, R7-12). */
    fun isOnline(nick: String): Boolean = synchronized(lock) {
        val pass = passesByNick[Names.key(nick)] ?: return false
        connsOf(pass).isNotEmpty()
    }

    /** Avisa a todas las páginas de que el servidor se apaga (R7-12); ver [Out.serverEnd]. */
    fun announceEnd(moving: Boolean) = synchronized(lock) {
        val text = Out.serverEnd(if (moving) "moving" else "closed")
        conns.values.toList().forEach { it.out(text) }
    }

    private var relayHosts: List<String> = emptyList()

    /** Quién tomaría el relevo, para que las páginas sepan adónde ir si este servidor cae. */
    fun setRelayHosts(hosts: List<String>) = synchronized(lock) {
        if (hosts == relayHosts) return@synchronized
        relayHosts = hosts.toList()
        val text = Out.relay(relayHosts)
        conns.values.filter { it.pass != null }.forEach { it.out(text) }
    }

    /**
     * Copia del chat para el relevo (R7-12): pases, salas, roles e historial reciente. Solo viaja
     * por la red local a los móviles con la app que tomarían el relevo; nunca va a disco.
     */
    fun snapshot(): String = synchronized(lock) {
        buildJsonObject {
            put("v", 1)
            put("server", serverName)
            put("allowRooms", allowRooms)
            put("uploadsDefault", uploadsDefault)
            putJsonArray("passes") {
                passesByKey.values.forEach { p ->
                    addJsonObject {
                        put("id", p.id)
                        put("key", p.key)
                        put("nick", p.nick)
                        put("color", p.color)
                        if (p.me.isNotEmpty()) put("me", p.me)
                        // v2: el host viaja en la copia; quien hereda solo sirve.
                        if (p.serverOwner) put("owner", true)
                    }
                }
            }
            putJsonArray("rooms") {
                rooms.values.filter { !it.help && it.origin == null }.forEach { r ->
                    addJsonObject {
                        put("id", r.id)
                        put("topic", r.topic)
                        r.ownerPassId?.let { put("owner", it) }
                        put("cap", r.capacity)
                        r.ownUploads?.let { put("uploads", it) }
                        put("private", r.private)
                        r.invite?.let { put("invite", it) }
                        put("bridged", r.bridged)
                        putJsonArray("mods") { r.mods.forEach { add(JsonPrimitive(it)) } }
                        putJsonArray("banned") { r.banned.forEach { add(JsonPrimitive(it)) } }
                        putJsonArray("admitted") { r.admitted.forEach { add(JsonPrimitive(it)) } }
                        putJsonArray("history") {
                            r.history.toList().takeLast(SNAPSHOT_HISTORY).forEach { h ->
                                addJsonObject {
                                    put("from", h.from)
                                    put("color", h.color)
                                    put("text", h.text)
                                    put("ts", h.ts)
                                    put("me", h.action)
                                    h.fromId?.let { put("fromId", it) }
                                    if (h.files.isNotEmpty()) put("files", Out.files(h.files))
                                    if (h.mentions.isNotEmpty()) put("mentions", Out.mentions(h.mentions))
                                }
                            }
                        }
                    }
                }
            }
        }.toString()
    }

    /**
     * Carga una copia de [snapshot] en un hub recién creado: quien toma el relevo sigue con las
     * mismas salas y los mismos pases, así cada página entra con su pase de siempre. El host del
     * servidor sigue siendo el de la copia (v2: quien hereda solo hereda la función de servir; si
     * el host vuelve con su pase, tiene sus poderes). False si la copia no vale.
     */
    fun restore(json: String): Boolean = synchronized(lock) {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return false
        fun JsonObject.s(name: String): String? = runCatching { get(name)?.jsonPrimitive?.contentOrNull }.getOrNull()
        fun JsonObject.b(name: String): Boolean = s(name) == "true"
        fun JsonObject.list(name: String): List<String> =
            runCatching { get(name)?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull().orEmpty()
        root.s("server")?.let { serverName = Names.cleanLine(it, Names.SERVER_MAX).ifEmpty { DEFAULT_SERVER_NAME } }
        allowRooms = root.s("allowRooms") != "false"
        // Las copias de antes de la 5b no traen el general: cada sala guardaba el suyo.
        val legacy = root["uploadsDefault"] == null
        uploadsDefault = root.s("uploadsDefault") == "true"
        val passes = runCatching { root["passes"]?.jsonArray }.getOrNull().orEmpty()
        passes.take(limits.maxPasses).forEach { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val id = o.s("id")?.takeIf { RESTORED_ID.matches(it) } ?: return@forEach
            val key = o.s("key")?.takeIf { RESTORED_ID.matches(it) } ?: return@forEach
            val nick = o.s("nick")?.let(Names::cleanNick) ?: return@forEach
            if (key in passesByKey || Names.key(nick) in passesByNick) return@forEach
            val pass = Pass(id, key, nick, serverOwner = o.b("owner"))
            Names.cleanColor(o.s("color"))?.let { pass.color = it }
            // Las copias antiguas no traen «me»: se queda vacío.
            pass.me = Names.cleanLine(o.s("me"), Names.ME_MAX)
            passesByKey[key] = pass
            passesByNick[Names.key(nick)] = pass
        }
        val ids = passesByKey.values.map { it.id }.toSet()
        val list = runCatching { root["rooms"]?.jsonArray }.getOrNull().orEmpty()
        list.take(limits.maxRooms).forEach { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            val id = o.s("id")?.let(Names::roomId) ?: return@forEach
            if (id in rooms) return@forEach
            val cap = o.s("cap")?.toIntOrNull()?.coerceIn(MIN_CAPACITY, limits.maxCapacity) ?: limits.defaultCapacity
            val owner = o.s("owner")?.takeIf { it in ids }
            val room = Room(id, Names.cleanLine(o.s("topic").orEmpty(), limits.maxTopic), owner, cap, help = false)
            room.private = o.b("private")
            room.invite = o.s("invite")?.takeIf { RESTORED_ID.matches(it) }
            room.bridged = o.b("bridged")
            room.mods += o.list("mods").filter { it in ids }
            room.banned += o.list("banned").filter { it in ids }
            room.admitted += o.list("admitted").filter { it in ids }
            runCatching { o["history"]?.jsonArray }.getOrNull().orEmpty().takeLast(limits.historyPerRoom).forEach { h ->
                val m = runCatching { h.jsonObject }.getOrNull() ?: return@forEach
                val from = m.s("from") ?: return@forEach
                val text = Names.cleanMessage(m.s("text").orEmpty(), limits.maxText).ifEmpty { return@forEach }
                room.history.addLast(
                    Said(
                        from,
                        Names.cleanColor(m.s("color")) ?: Names.defaultColor(from),
                        text,
                        m.s("ts")?.toLongOrNull() ?: 0L,
                        m.b("me"),
                        fromId = m.s("fromId")?.takeIf { RESTORED_ID.matches(it) },
                        files = restoredFiles(m),
                        mentions = restoredMentions(m),
                    ),
                )
            }
            rooms[id] = room
            listener.roomCreated(id)
            room.ownUploads = when (o.s("uploads")) {
                "true" -> true
                "false" -> false
                else -> if (legacy) false else null
            }
            if (uploadsOf(room)) listener.uploadsChanged(id, true)
        }
        broadcastRooms()
        true
    }

    /** Las citas de un mensaje de la copia del relevo; lo que no cuadre se descarta. */
    private fun restoredFiles(m: JsonObject): List<FileRef> =
        runCatching { m["files"]?.jsonArray }.getOrNull().orEmpty().take(MAX_CITES).mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            fun s(name: String) = runCatching { o[name]?.jsonPrimitive?.contentOrNull }.getOrNull()
            val id = s("id")?.takeIf { RESTORED_ID.matches(it) } ?: return@mapNotNull null
            FileRef(
                id = id,
                name = Names.cleanLine(s("name").orEmpty(), MAX_FILE_NAME).ifEmpty { return@mapNotNull null },
                label = Names.cleanLine(s("label").orEmpty(), MAX_LABEL),
                kind = s("kind")?.takeIf { it in KINDS } ?: "otro",
                by = s("by")?.let { Names.cleanLine(it, Names.SERVER_MAX) },
                byId = s("byId")?.takeIf { RESTORED_ID.matches(it) },
                auto = s("auto") != "false",
            )
        }

    private fun restoredMentions(m: JsonObject): List<PassInfo> =
        runCatching { m["mentions"]?.jsonArray }.getOrNull().orEmpty().take(MAX_CITES).mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = runCatching { o["id"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                ?.takeIf { RESTORED_ID.matches(it) } ?: return@mapNotNull null
            val nick = runCatching { o["nick"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                ?.let(Names::cleanNick) ?: return@mapNotNull null
            PassInfo(id, nick)
        }

    /** Cierra todas las conexiones y lo olvida todo (al parar la sesión). */
    fun shutdown() = synchronized(lock) {
        conns.values.toList().forEach { runCatching { it.close() } }
        conns.clear()
        bridges.values.toList().forEach { runCatching { it.close() } }
        bridges.clear()
        seen.clear()
        passesByKey.clear()
        passesByNick.clear()
        rooms.values.forEach { it.history.clear() }
        rooms.keys.filter { it != HelpBot.ROOM }.forEach { listener.roomClosed(it) }
        rooms.clear()
    }

    // ---------------------------------------------------------------- Protocolo

    private fun handle(conn: Conn, text: String) {
        if (!conn.open) return
        when (val msg = ClientMessage.parse(text)) {
            null -> conn.out(Out.error("Mensaje no válido."))

            is ClientMessage.Hello -> if (conn.control.take()) hello(conn, msg) else conn.out(Out.error(SLOW_DOWN))

            is ClientMessage.Say -> conn.pass?.let { pass ->
                listener.activity()
                say(conn, pass, msg.room, msg.text, msg.ref)
            } ?: conn.out(Out.needNick("missing"))

            is ClientMessage.Join -> withControl(conn) { pass -> join(conn, pass, msg.room, msg.code) }

            is ClientMessage.Part -> withControl(conn) { part(conn, Names.roomId(msg.room) ?: msg.room, "part") }

            is ClientMessage.Me -> withControl(conn) { pass -> setMe(pass, msg.text) }
        }
    }

    /** Entrar o salir: hace falta pase y no ir demasiado rápido. */
    private inline fun withControl(conn: Conn, action: (Pass) -> Unit) {
        val pass = conn.pass ?: return conn.out(Out.needNick("missing"))
        if (!conn.control.take()) return conn.out(Out.error(SLOW_DOWN))
        listener.activity()
        action(pass)
    }

    private fun hello(conn: Conn, msg: ClientMessage.Hello) {
        val wantedNick = msg.nick?.takeIf { it.isNotBlank() }
        val known = msg.key?.let { passesByKey[it] }
        val pass = when {
            known != null -> {
                if (wantedNick != null && Names.key(wantedNick) != Names.key(known.nick)) rename(known, wantedNick)
                Names.cleanColor(msg.color)?.let { recolor(known, it) }
                msg.me?.let { setMe(known, it) }
                known
            }

            wantedNick == null -> return conn.out(Out.needNick(if (msg.key != null) "unknown" else "missing"))

            else -> {
                val nick = Names.cleanNick(wantedNick) ?: return conn.out(Out.needNick("invalid"))
                if (passesByKey.size >= limits.maxPasses) return conn.out(Out.error("El servidor está lleno."))
                if (conn.created >= PASSES_PER_CONNECTION) return conn.out(Out.error(SLOW_DOWN))
                conn.created++
                newPass(nick, serverOwner = false).also { p ->
                    Names.cleanColor(msg.color)?.let { p.color = it }
                    p.me = Names.cleanLine(msg.me, Names.ME_MAX)
                }
            }
        }
        if (conn.pass != null && conn.pass !== pass) conn.rooms.toList().forEach { part(conn, it, "part") }
        conn.pass = pass
        conn.out(welcome(pass))
        conn.out(Out.rooms(visibleRooms(pass), serverName, canCreate(pass)))
        if (relayHosts.isNotEmpty()) conn.out(Out.relay(relayHosts))
        listener.activity()
    }

    private fun say(conn: Conn, pass: Pass, roomRaw: String, raw: String, ref: String? = null) {
        if (raw.length > limits.maxText * 2) return conn.out(Out.error("Mensaje demasiado largo.", ref))
        val text = Names.cleanMessage(raw, limits.maxText)
        if (text.isEmpty()) return
        if (!conn.talk.take()) return conn.out(Out.error(SLOW_DOWN, ref))
        val roomId = Names.roomId(roomRaw) ?: roomRaw
        // Los comandos van en una sola línea.
        if (text.startsWith("/")) return command(conn, pass, roomId, text.replace('\n', ' '))
        val room = presentIn(conn, pass, roomId) ?: return
        if (room.help) {
            val reply = HelpBot.answer(text)
            return conn.out(Out.bot(room.id, reply.text, reply.links))
        }
        speak(room, pass, text, action = false)
    }

    /** La única respuesta a «¿está [passId] en la sala [roomId]?»: alguna de sus conexiones está dentro. */
    fun isPresent(passId: String, roomId: String): Boolean = synchronized(lock) {
        conns.values.any { it.pass?.id == passId && roomId in it.rooms }
    }

    /**
     * La sala [roomId] si [pass] está en ella. Si la persona está pero no por [conn] (una conexión
     * nueva que aún no ha vuelto a entrar, otra pestaña), esa conexión entra ahora; quien no está
     * recibe el error, como siempre.
     */
    private fun presentIn(conn: Conn, pass: Pass, roomId: String): Room? {
        val room = rooms[roomId]
        if (room != null && roomId !in conn.rooms && connsOf(pass).any { roomId in it.rooms }) join(conn, pass, roomId)
        return room?.takeIf { roomId in conn.rooms } ?: null.also { conn.out(Out.error("No estás en esa sala.")) }
    }

    // ---------------------------------------------------------------- Comandos

    private fun command(conn: Conn, pass: Pass, roomId: String, text: String) {
        val name = text.removePrefix("/").substringBefore(' ').lowercase()
        val arg = text.substringAfter(' ', "").trim()
        val room = rooms[roomId]?.takeIf { roomId in conn.rooms }
        when (name) {
            "comandos", "commands", "ayuda", "help" -> conn.out(Out.bot(roomId, HelpBot.commands))

            "salas", "rooms", "list" -> conn.out(Out.rooms(visibleRooms(pass), serverName, canCreate(pass)))

            "join", "j" -> join(conn, pass, arg.substringBefore(' '), arg.substringAfter(' ', "").trim())

            "part", "salir" -> part(conn, Names.roomId(arg) ?: roomId, "part")

            "crear", "create" -> create(conn, pass, arg)

            "nick" -> {
                if (rename(pass, arg)) {
                    conn.out(welcome(pass))
                } else {
                    conn.out(Out.error("Ese nickname no vale: 2 a 20 letras o números."))
                }
            }

            "me" -> {
                if (room == null || room.help ||
                    arg.isEmpty()
                ) {
                    return conn.out(Out.error("Escribe /me y lo que haces, dentro de una sala."))
                }
                speak(room, pass, Names.cleanMessage(arg, limits.maxText), action = true)
            }

            "msg", "m" -> privateMessage(conn, pass, arg)

            "who", "quien" -> room?.let { conn.out(Out.members(it.id, members(it))) }
                ?: conn.out(Out.error("Entra primero en una sala."))

            "lento", "slow", "unirse", "share", "irc" -> {
                val reply = HelpBot.answer(name)
                conn.out(Out.bot(roomId, reply.text, reply.links))
            }

            else -> moderation(conn, pass, room, name, arg)
        }
    }

    private fun moderation(conn: Conn, pass: Pass, room: Room?, name: String, arg: String) {
        if (name !in MOD_COMMANDS) return conn.out(Out.error("No conozco /$name. Escribe /comandos."))
        if (room == null || room.help) return conn.out(Out.error("Eso se hace dentro de una sala tuya."))
        val isOwner = room.ownerPassId == pass.id
        val isMod = isOwner || pass.id in room.mods
        val ownerOnly = name in OWNER_COMMANDS
        if (!isMod || (ownerOnly && !isOwner)) {
            return conn.out(Out.error(if (ownerOnly) ONLY_OWNER else ONLY_MODS))
        }
        when (name) {
            "kick", "ban" -> {
                val target =
                    passByNick(arg) ?: return conn.out(Out.error(NO_SUCH_NICK))
                if (target.id == room.ownerPassId || (!isOwner && target.id in room.mods)) {
                    return conn.out(Out.error("No puedes echar a esa persona."))
                }
                if (name == "ban") room.banned += target.id
                // En una sala privada, echar también quita la entrada: volver pide invitación.
                room.admitted -= target.id
                connsOf(target).forEach { part(it, room.id, name) }
                broadcast(
                    room,
                    Out.notice(
                        room.id,
                        if (name ==
                            "ban"
                        ) {
                            "${target.nick} ha sido bloqueado."
                        } else {
                            "${target.nick} ha sido expulsado."
                        },
                    ),
                )
            }

            "unban" -> {
                val target =
                    passByNick(arg) ?: return conn.out(Out.error(NO_SUCH_NICK))
                room.banned -= target.id
                conn.out(Out.notice(room.id, "${target.nick} puede volver a entrar."))
            }

            "topic", "tema" -> {
                room.topic = Names.cleanLine(arg, limits.maxTopic)
                broadcast(room, Out.notice(room.id, "Tema: ${room.topic.ifEmpty { "(sin tema)" }}"))
                broadcastRooms()
            }

            "limit", "aforo" -> {
                val n = arg.toIntOrNull()?.takeIf { it in MIN_CAPACITY..limits.maxCapacity }
                    ?: return conn.out(Out.error("El aforo va de $MIN_CAPACITY a ${limits.maxCapacity}."))
                room.capacity = n
                broadcast(room, Out.notice(room.id, "Aforo: $n personas."))
                broadcastRooms()
            }

            "mod", "unmod" -> {
                val target =
                    passByNick(arg) ?: return conn.out(Out.error(NO_SUCH_NICK))
                if (target.id == room.ownerPassId) return
                if (name == "mod") room.mods += target.id else room.mods -= target.id
                broadcast(
                    room,
                    Out.notice(
                        room.id,
                        if (name ==
                            "mod"
                        ) {
                            "${target.nick} es moderador."
                        } else {
                            "${target.nick} ya no es moderador."
                        },
                    ),
                )
                broadcastMembers(room)
            }

            "subidas", "uploads" -> {
                val own = when {
                    arg.lowercase() in DEFAULT_WORDS -> null
                    else -> yesNo(arg) ?: return conn.out(Out.error(UPLOADS_USAGE))
                }
                setUploads(room, own)
            }

            "cerrar", "close" -> closeRoom(room)

            "privada", "private" -> {
                val on = yesNo(arg) ?: return conn.out(Out.error("Escribe /privada si o /privada no."))
                room.private = on
                if (on) room.bridged = false
                if (on) {
                    if (room.invite == null) room.invite = randomId()
                    room.admitted += passesIn(room)
                }
                broadcast(
                    room,
                    Out.notice(room.id, if (on) "La sala es privada: solo con invitación." else "La sala es pública."),
                )
                broadcastRooms()
            }

            "puente", "bridge" -> {
                val on = yesNo(arg) ?: return conn.out(Out.error("Escribe /puente si o /puente no."))
                // Una sala privada no sale de su red: al otro lado no hay invitaciones que la guarden.
                if (on && room.private) return conn.out(Out.error("Una sala privada no cruza el puente."))
                room.bridged = on
                broadcast(
                    room,
                    Out.notice(
                        room.id,
                        if (on) "Sala enlazada con otras redes por el puente." else "La sala ya no cruza el puente.",
                    ),
                )
                broadcastRooms()
            }

            "invitar", "invite" -> {
                if (room.private && (arg.lowercase() in setOf("nueva", "new") || room.invite == null)) {
                    if (!isOwner && room.invite != null) return conn.out(Out.error(ONLY_OWNER))
                    room.invite = randomId()
                }
                conn.out(Out.invite(room.id, if (room.private) room.invite else null))
            }
        }
    }

    private fun create(conn: Conn, pass: Pass, arg: String) {
        if (!canCreate(pass)) return conn.out(Out.error("En este servidor no se pueden crear salas."))
        val parts = arg.split(' ').filter { it.isNotBlank() }
        val capacity = parts.lastOrNull()?.toIntOrNull()
        val nameText = (if (capacity != null) parts.dropLast(1) else parts).joinToString(" ")
        val id =
            Names.roomId(nameText)
                ?: return conn.out(Out.error("Nombre de sala no válido: de 2 a 24 letras o números."))
        if (id in rooms) return conn.out(Out.error("Ya existe #$id."))
        if (rooms.values.count { !it.help && it.origin == null } >= limits.maxRooms) {
            return conn.out(Out.error("No caben más salas en este servidor."))
        }
        if (rooms.values.count { it.ownerPassId == pass.id } >= limits.maxRoomsPerPass) {
            return conn.out(Out.error("Ya tienes ${limits.maxRoomsPerPass} salas."))
        }
        val cap = (capacity ?: limits.defaultCapacity).coerceIn(MIN_CAPACITY, limits.maxCapacity)
        // 5b: las salas nuevas siguen el ajuste general; su host lo cambia con /subidas.
        val room = Room(id, "", pass.id, cap, help = false)
        rooms[id] = room
        listener.roomCreated(id)
        if (uploadsDefault) listener.uploadsChanged(id, true)
        broadcastRooms()
        join(conn, pass, id)
    }

    private fun join(conn: Conn, pass: Pass, raw: String, code: String? = null) {
        val id =
            Names.roomId(raw) ?: return conn.out(Out.error("Escribe el nombre de la sala, por ejemplo /join #fiesta."))
        val room = rooms[id] ?: return conn.out(Out.error("No existe #$id. Puedes crearla con /crear #$id."))
        if (pass.id in room.banned) return conn.out(Out.error("No puedes entrar en #$id."))
        if (room.private && !canSee(room, pass)) {
            if (code.isNullOrEmpty() || code != room.invite) {
                return conn.out(Out.error("#$id es privada: necesitas una invitación."))
            }
            room.admitted += pass.id
        }
        val already = passesIn(room).contains(pass.id)
        if (!already && !room.help &&
            passesIn(room).size >= room.capacity
        ) {
            return conn.out(Out.error("#$id está llena."))
        }
        val firstConn = connsOf(pass).none { id in it.rooms }
        conn.rooms += id
        conn.out(
            Out.joined(
                info(room),
                roleOf(room, pass),
                if (room.help) emptyList() else members(room),
                if (room.help) HelpBot.pinned else emptyList(),
                room.history.toList(),
            ),
        )
        if (!room.help && firstConn) {
            broadcast(room, Out.notice(room.id, "${pass.nick} ha entrado."), except = conn)
            broadcastMembers(room)
        }
        broadcastRooms()
    }

    /** Saca una conexión de una sala. [reason]: `part`, `kick`, `ban` o `closed`. */
    private fun part(conn: Conn, roomId: String, reason: String) {
        if (!conn.rooms.remove(roomId)) return
        conn.out(Out.left(roomId, reason))
        val room = rooms[roomId] ?: return
        val pass = conn.pass ?: return
        if (!room.help && connsOf(pass).none { roomId in it.rooms }) {
            if (reason == "part") broadcast(room, Out.notice(room.id, "${pass.nick} ha salido."))
            broadcastMembers(room)
        }
        broadcastRooms()
    }

    private fun privateMessage(conn: Conn, pass: Pass, arg: String) {
        val to = arg.substringBefore(' ')
        val text = arg.substringAfter(' ', "").trim()
        if (to.isEmpty() || text.isEmpty()) return conn.out(Out.error("Escribe /msg nick texto."))
        // v2: el chat privado de la página escribe a `{@id}`, así no se pierde si cambia el nick.
        val byId = MENTION.matchEntire(to)?.groupValues?.get(1)
            ?.let { id -> passesByKey.values.firstOrNull { it.id == id } }
        val target = byId ?: passByNick(to) ?: return conn.out(Out.error(NO_SUCH_NICK))
        val targets = connsOf(target)
        if (targets.isEmpty()) return conn.out(Out.error("${target.nick} no está conectado."))
        val out = Out.private(PassInfo(pass.id, pass.nick), PassInfo(target.id, target.nick), pass.color, text, clock())
        targets.forEach { it.out(out) }
        connsOf(pass).filter { it !in targets }.forEach { it.out(out) }
    }

    /** Un mensaje a la sala: se reparte y se queda en el historial corto de la sala. */
    private fun speak(room: Room, pass: Pass, text: String, action: Boolean) {
        val said =
            Said(
                pass.nick,
                pass.color,
                text,
                clock(),
                action,
                fromId = pass.id,
                files = citedFiles(room.id, text),
                mentions = mentioned(text),
            )
        room.history.addLast(said)
        while (room.history.size > limits.historyPerRoom) room.history.removeFirst()
        broadcast(room, Out.message(room.id, said))
        if (room.bridged && !room.private && bridges.isNotEmpty()) {
            val id = randomId()
            remember(id)
            // Las citas no cruzan: en la otra red esos archivos no existen. Va su nombre.
            relay(Out.bridgeMessage(id, room.id, serverName, said.copy(text = plain(said))), except = null)
        }
    }

    /** Los archivos citados en [text] que existen en la sala, sin repetir y como mucho [MAX_CITES]. */
    private fun citedFiles(roomId: String, text: String): List<FileRef> = FILE_CITE.findAll(text)
        .map { it.groupValues[1] }
        .distinct()
        .take(MAX_CITES)
        .mapNotNull { runCatching { files(roomId, it) }.getOrNull() }
        .toList()

    /** Las personas mencionadas en [text] que existen, sin repetir y como mucho [MAX_CITES]. */
    private fun mentioned(text: String): List<PassInfo> = MENTION.findAll(text)
        .map { it.groupValues[1] }
        .distinct()
        .take(MAX_CITES)
        .mapNotNull { id -> passesByKey.values.firstOrNull { it.id == id }?.let { PassInfo(it.id, it.nick) } }
        .toList()

    /** El texto con cada cita y mención cambiada por algo legible (para el puente). */
    private fun plain(said: Said): String {
        val files = FILE_CITE.replace(said.text) { m ->
            said.files.firstOrNull { it.id == m.groupValues[1] }?.let { "[${it.name}]" } ?: m.value
        }
        return MENTION.replace(files) { m ->
            said.mentions.firstOrNull { it.id == m.groupValues[1] }?.let { "@${it.nick}" } ?: m.value
        }
    }

    // ---------------------------------------------------------------- Puente (C5-09)

    private fun bridgeReceive(bridge: Bridge, text: String) {
        if (!bridge.open || text.length > ClientMessage.MAX_FRAME_CHARS) return
        val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
        fun str(name: String): String? = runCatching { obj[name]?.jsonPrimitive?.contentOrNull }.getOrNull()
        when (str("t")) {
            "bhello" -> {
                bridge.server = Names.cleanLine(str("server"), Names.SERVER_MAX).ifEmpty { DEFAULT_SERVER_NAME }
                bridge.announced = null
                announceRooms(bridge)
            }

            "brooms" -> {
                val via = bridge.server ?: return
                if (!bridge.bucket.take()) return
                val list = runCatching { obj["rooms"]?.jsonArray }.getOrNull() ?: return
                mirrorRooms(bridge, via, list)
            }

            "bmsg" -> {
                val via = bridge.server ?: return
                if (!bridge.bucket.take()) return
                val id = str("id")?.takeIf { BRIDGE_ID.matches(it) } ?: return
                if (id in seen) return
                remember(id)
                val room =
                    rooms[Names.roomId(str("room")) ?: return]?.takeIf { it.bridged && !it.help && !it.private }
                        ?: return
                val from = Names.cleanNick(str("from")) ?: return
                val origin = Names.cleanLine(str("server"), Names.SERVER_MAX).ifEmpty { via }
                val body = Names.cleanMessage(str("text").orEmpty(), limits.maxText).ifEmpty { return }
                val color = Names.cleanColor(str("color")) ?: Names.defaultColor(from)
                val said = Said("$from@$origin", color, body, clock(), action = str("kind") == "me")
                room.history.addLast(said)
                while (room.history.size > limits.historyPerRoom) room.history.removeFirst()
                broadcast(room, Out.message(room.id, said))
                // Sigue hacia los demás servidores enlazados, con el mismo id y el origen intacto.
                relay(text, except = bridge)
            }
        }
    }

    /**
     * Las salas compartidas de [via] (5b): las que no hay aquí se crean como suyas, las que ya no
     * manda se cierran. Una sala de aquí con el mismo nombre no se toca (si las dos cruzan el
     * puente, ya están enlazadas por el nombre).
     */
    private fun mirrorRooms(bridge: Bridge, via: String, list: JsonArray) {
        val wanted = linkedMapOf<String, Pair<String, String?>>()
        list.take(limits.maxRooms).forEach { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
            fun s(name: String) = runCatching { o[name]?.jsonPrimitive?.contentOrNull }.getOrNull()
            val id = Names.roomId(s("id").orEmpty())?.takeIf { it != HelpBot.ROOM } ?: return@forEach
            wanted[id] = Names.cleanLine(s("topic").orEmpty(), limits.maxTopic) to s("owner")?.let(Names::cleanNick)
        }
        var changed = false
        rooms.values.filter { it.origin?.bridgeId == bridge.id && it.id !in wanted }.forEach {
            closeRoom(it)
            changed = true
        }
        wanted.forEach { (id, value) ->
            val (topic, creator) = value
            val room = rooms[id]
            when {
                room == null -> {
                    rooms[id] = Room(id, topic, null, limits.maxCapacity, help = false).also {
                        it.bridged = true
                        it.origin = Origin(bridge.id, via, creator)
                    }
                    listener.roomCreated(id)
                    changed = true
                }

                room.origin?.bridgeId == bridge.id && room.topic != topic -> {
                    room.topic = topic
                    changed = true
                }
            }
        }
        if (changed) broadcastRooms()
    }

    /** Manda a [bridge] las salas de aquí que cruzan el puente, si cambiaron desde la última vez. */
    private fun announceRooms(bridge: Bridge) {
        if (bridge.server == null || !bridge.open) return
        val shared = rooms.values.filter { it.bridged && !it.private && !it.help && it.origin == null }.map {
            Triple(
                it.id,
                it.topic,
                it.ownerPassId?.let { id ->
                    passesByKey.values.firstOrNull { p -> p.id == id }?.nick
                },
            )
        }
        val text = Out.bridgeRooms(shared)
        if (text == bridge.announced) return
        bridge.announced = text
        if (!bridge.send(text)) {
            bridge.open = false
            bridges.remove(bridge.id)
            runCatching { bridge.close() }
        }
    }

    private fun relay(text: String, except: Bridge?) {
        bridges.values.toList().filter { it !== except && it.server != null }.forEach { b ->
            val ok = runCatching { b.send(text) }.getOrDefault(false)
            if (!ok) {
                b.open = false
                bridges.remove(b.id)
                runCatching { b.close() }
            }
        }
    }

    private fun remember(id: String) {
        seen += id
        if (seen.size > SEEN_MAX) seen.remove(seen.first())
    }

    private fun welcome(pass: Pass): String =
        Out.welcome(pass.id, pass.nick, pass.key, pass.color, serverName, canCreate(pass), pass.serverOwner, pass.me)

    /** Cambia el color y lo avisa en las salas donde está. */
    private fun recolor(pass: Pass, color: String) {
        if (pass.color == color) return
        pass.color = color
        rooms.values.filter { r -> !r.help && connsOf(pass).any { r.id in it.rooms } }.forEach(::broadcastMembers)
    }

    /** Cambia el «me» (vacío lo borra) y reenvía la lista en las salas donde está, como [recolor]. */
    private fun setMe(pass: Pass, raw: String) {
        val me = Names.cleanLine(raw, Names.ME_MAX)
        if (pass.me == me) return
        pass.me = me
        rooms.values.filter { r -> !r.help && connsOf(pass).any { r.id in it.rooms } }.forEach(::broadcastMembers)
    }

    private fun closeRoom(room: Room) {
        conns.values.filter { room.id in it.rooms }.forEach { part(it, room.id, "closed") }
        rooms.remove(room.id)
        room.history.clear()
        listener.roomClosed(room.id)
        broadcastRooms()
    }

    /** [own]: el ajuste propio de la sala, o null para volver al general del servidor. */
    private fun setUploads(room: Room, own: Boolean?) {
        val before = uploadsOf(room)
        room.ownUploads = own
        if (uploadsOf(room) != before) listener.uploadsChanged(room.id, uploadsOf(room))
        broadcast(room, Out.notice(room.id, uploadsNotice(room)))
        broadcastRooms()
    }

    private fun uploadsOf(room: Room): Boolean =
        !room.help && room.origin == null && (room.ownUploads ?: uploadsDefault)

    private fun uploadsNotice(room: Room): String {
        val state =
            if (uploadsOf(
                    room,
                )
            ) {
                "Ya se pueden subir archivos a esta sala"
            } else {
                "Las subidas de esta sala están cerradas"
            }
        return state +
            if (room.ownUploads == null) " (ajuste general del servidor)." else " (ajuste propio de la sala)."
    }

    // ---------------------------------------------------------------- Pases

    private fun newPass(nick: String, serverOwner: Boolean): Pass {
        val pass = Pass(randomId(), randomId(), uniqueNick(nick), serverOwner)
        passesByKey[pass.key] = pass
        passesByNick[Names.key(pass.nick)] = pass
        return pass
    }

    private fun rename(pass: Pass, wanted: String): Boolean {
        val nick = Names.cleanNick(wanted) ?: return false
        if (Names.key(nick) == Names.key(pass.nick)) return true
        val old = pass.nick
        passesByNick.remove(Names.key(old))
        pass.nick = uniqueNick(nick)
        passesByNick[Names.key(pass.nick)] = pass
        rooms.values.filter { r -> !r.help && passesIn(r).contains(pass.id) }.forEach { r ->
            broadcast(r, Out.notice(r.id, "$old ahora es ${pass.nick}."))
            broadcastMembers(r)
        }
        broadcastRooms()
        return true
    }

    /** Si el nickname ya es de otro, se le añade un número: `neo`, `neo2`, `neo3`… */
    private fun uniqueNick(nick: String): String {
        if (Names.key(nick) !in passesByNick) return nick
        var n = 2
        while (true) {
            val suffix = n.toString()
            val candidate = nick.take(Names.NICK_MAX - suffix.length) + suffix
            if (Names.key(candidate) !in passesByNick) return candidate
            n++
        }
    }

    // ---------------------------------------------------------------- Ayudantes

    private fun passByNick(nick: String): Pass? = passesByNick[Names.key(nick)]

    /** «sí»/«no» de los comandos que encienden o apagan algo; null si no es ninguno. */
    private fun yesNo(arg: String): Boolean? = when (arg.lowercase()) {
        "si", "sí", "yes", "on", "1" -> true
        "no", "off", "0" -> false
        else -> null
    }

    private fun canCreate(pass: Pass) = allowRooms || pass.serverOwner

    /** Una sala privada solo la ven su host, sus moderadores y quien ya entró con invitación. */
    private fun canSee(room: Room, pass: Pass): Boolean =
        !room.private || pass.id == room.ownerPassId || pass.id in room.mods || pass.id in room.admitted

    private fun visibleRooms(pass: Pass): List<RoomInfo> =
        rooms.values.filter { canSee(it, pass) && !(it.help && helpHidden) }.map(::info)

    private fun roleOf(room: Room, pass: Pass): Role = when (pass.id) {
        room.ownerPassId -> Role.OWNER
        in room.mods -> Role.MOD
        else -> Role.MEMBER
    }

    private fun passesIn(room: Room): Set<String> =
        conns.values.filter { room.id in it.rooms }.mapNotNull { it.pass?.id }.toSet()

    private fun members(room: Room): List<Member> =
        conns.values.filter { room.id in it.rooms }.mapNotNull { it.pass }.distinctBy { it.id }
            .map { Member(it.nick, roleOf(room, it), it.color, it.id, it.me) }
            .sortedWith(compareBy({ it.role.ordinal }, { Names.key(it.nick) }))

    private fun connsOf(pass: Pass): List<Conn> = conns.values.filter { it.pass === pass }

    private fun info(room: Room) = RoomInfo(
        id = room.id,
        topic = room.topic,
        ownerNick = room.origin?.let { o -> o.creator?.let { "$it@${o.server}" } }
            ?: room.ownerPassId?.let { id -> passesByKey.values.firstOrNull { it.id == id }?.nick },
        count = if (room.help) 0 else passesIn(room).size,
        capacity = room.capacity,
        help = room.help,
        uploads = uploadsOf(room),
        uploadsOwn = room.ownUploads != null,
        origin = room.origin?.server,
        private = room.private,
        bridged = room.bridged,
    )

    private fun broadcast(room: Room, text: String, except: Conn? = null) {
        conns.values.filter { room.id in it.rooms && it !== except }.forEach { it.out(text) }
    }

    private fun broadcastMembers(room: Room) = broadcast(room, Out.members(room.id, members(room)))

    private fun broadcastRooms() {
        conns.values.toList().forEach { c ->
            c.pass?.let { c.out(Out.rooms(visibleRooms(it), serverName, canCreate(it))) }
        }
        // 5b: cualquier cambio de salas puede cambiar las que se comparten con los servidores unidos.
        bridges.values.toList().forEach(::announceRooms)
    }

    private fun Conn.out(text: String) {
        if (!open) return
        val ok = runCatching { send(text) }.getOrDefault(false)
        if (!ok) {
            // Conexión atascada: se cierra para no llenar la memoria del servidor.
            open = false
            runCatching { close() }
            drop(this)
        }
    }

    private fun drop(conn: Conn) {
        if (conns.remove(conn.id) == null) return
        conn.open = false
        val pass = conn.pass
        val left = conn.rooms.toList()
        conn.rooms.clear()
        if (pass != null) {
            left.mapNotNull { rooms[it] }.filter { !it.help }.forEach { room ->
                if (connsOf(pass).none { room.id in it.rooms }) {
                    broadcast(room, Out.notice(room.id, "${pass.nick} se ha ido."))
                    broadcastMembers(room)
                }
            }
            broadcastRooms()
        }
    }

    private fun randomId(): String {
        val bytes = ByteArray(ID_BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_SERVER_NAME = "Sendo"
        const val DEFAULT_HOST_NICK = "invitado"
        const val MIN_CAPACITY = 2

        /** 16 bytes = 128 bits: el pase no se puede adivinar. */
        private const val ID_BYTES = 16

        /** `/subidas general`: la sala vuelve a usar el ajuste general del servidor. */
        private val DEFAULT_WORDS = setOf("general", "defecto", "default", "auto")
        private const val UPLOADS_USAGE = "Escribe /subidas si, /subidas no o /subidas general."

        /** Lo que admite un puente: más que una persona, porque junta a toda otra red. */
        private const val BRIDGE_BURST = 60
        private const val BRIDGE_REFILL = 20.0
        private const val SEEN_MAX = 2_000

        /** Mensajes por sala que viajan en la copia del relevo. */
        private const val SNAPSHOT_HISTORY = 50
        private val RESTORED_ID = Regex("^[A-Za-z0-9_-]{4,64}$")
        private val BRIDGE_ID = Regex("^[A-Za-z0-9_-]{8,64}$")

        private const val ONLY_OWNER = "Solo el host de la sala puede hacer eso."
        private const val ONLY_MODS = "Solo el host de la sala y sus moderadores pueden hacer eso."

        private val OWNER_COMMANDS =
            setOf(
                "topic", "tema", "limit", "aforo", "mod", "unmod", "subidas", "uploads", "cerrar", "close",
                "privada", "private", "puente", "bridge",
            )

        /** Cita de un archivo en un mensaje (v2): `{f:id}` con el id de la biblioteca. */
        private val FILE_CITE = Regex("""\{f:([A-Za-z0-9_-]{4,64})\}""")
        private const val MAX_CITES = 6

        /** Mención (v2): `{@id}` con el id del pase. */
        private val MENTION = Regex("""\{@([A-Za-z0-9_-]{4,64})\}""")
        private const val MAX_FILE_NAME = 200
        private const val MAX_LABEL = 40
        private val KINDS = setOf("foto", "video", "audio", "documento", "otro")
        private const val NO_SUCH_NICK = "No hay nadie con ese nickname."
        private const val SLOW_DOWN = "Vas muy rápido: espera un momento."
        private const val CONTROL_BURST = 30
        private const val CONTROL_REFILL = 2.0
        private const val PASSES_PER_CONNECTION = 3
        private val MOD_COMMANDS = OWNER_COMMANDS + setOf("kick", "ban", "unban", "invitar", "invite")
    }
}

/** Cubo de fichas: [burst] acciones seguidas y luego [perSecond] por segundo. */
private class TokenBucket(private val burst: Int, private val perSecond: Double, private val clock: () -> Long) {
    private var tokens = burst.toDouble()
    private var last = clock()

    fun take(): Boolean {
        val now = clock()
        tokens = (tokens + (now - last) / 1000.0 * perSecond).coerceAtMost(burst.toDouble())
        last = now
        if (tokens < 1.0) return false
        tokens -= 1.0
        return true
    }
}
