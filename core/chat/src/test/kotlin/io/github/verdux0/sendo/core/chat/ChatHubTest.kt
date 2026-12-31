package io.github.verdux0.sendo.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHubTest {
    private var now = 1_000_000L
    private val created = mutableListOf<String>()
    private val closed = mutableListOf<String>()
    private val uploads = mutableMapOf<String, Boolean>()
    private val hub = ChatHub(
        serverName = "Fiesta",
        listener = object : ChatListener {
            override fun roomCreated(roomId: String) {
                created += roomId
            }

            override fun roomClosed(roomId: String) {
                closed += roomId
            }

            override fun uploadsChanged(roomId: String, allowed: Boolean) {
                uploads[roomId] = allowed
            }
        },
        clock = { now },
    )

    private inner class Client {
        val inbox = mutableListOf<JsonObject>()
        var closedByServer = false
        var accept = true
        val link = hub.open(
            send = { text ->
                if (accept) inbox += Json.parseToJsonElement(text).jsonObject
                accept
            },
            close = { closedByServer = true },
        )

        fun hello(nick: String?, key: String? = null) {
            val fields = listOfNotNull(
                "\"t\":\"hello\"",
                nick?.let { "\"nick\":\"$it\"" },
                key?.let { "\"key\":\"$it\"" },
            )
            link.receive("{" + fields.joinToString(",") + "}")
        }

        fun say(room: String, text: String) = link.receive("{\"t\":\"say\",\"room\":\"$room\",\"text\":\"$text\"}")

        fun join(room: String) = link.receive("{\"t\":\"join\",\"room\":\"$room\"}")

        fun of(type: String) = inbox.filter { it.str("t") == type }

        fun last(type: String) = of(type).lastOrNull()

        val nick get() = last("welcome")?.str("nick")
        val key get() = last("welcome")?.str("key")

        fun clear() = inbox.clear()

        fun texts(room: String) = of("msg").filter { it.str("room") == room }.map {
            it.str("from") + "> " +
                it.str("text")
        }
    }

    private fun JsonObject.str(name: String) = this[name]?.jsonPrimitive?.content

    private fun registered(nick: String) = Client().also { it.hello(nick) }

    @Test
    fun helloWithoutNickAsksForOne() {
        val c = Client()
        c.hello(null)
        assertEquals("missing", c.last("need_nick")?.str("reason"))
        c.say("ayuda", "hola")
        assertEquals(2, c.of("need_nick").size)
    }

    @Test
    fun invalidAndReservedNicksAreRejected() {
        listOf("a", "con espacios", "sendo", "x".repeat(21), "<b>").forEach {
            val c = Client()
            c.hello(it)
            assertEquals(it, "invalid", c.last("need_nick")?.str("reason"))
        }
    }

    @Test
    fun takenNickGetsNumberAndKeyRestoresPass() {
        val a = registered("Neo")
        val b = registered("neo")
        assertEquals("Neo", a.nick)
        assertEquals("neo2", b.nick)
        // Reconectar con la clave guardada recupera el mismo nickname, aunque no se mande.
        val again = Client()
        again.hello(null, a.key)
        assertEquals("Neo", again.nick)
        val unknown = Client()
        unknown.hello(null, "inventada")
        assertEquals("unknown", unknown.last("need_nick")?.str("reason"))
    }

    @Test
    fun welcomeListsHelpRoomAndServerName() {
        val c = registered("neo")
        val rooms = c.last("rooms")!!
        assertEquals("Fiesta", rooms.str("server"))
        val first = rooms["list"]!!.jsonArray.first().jsonObject
        assertEquals("ayuda", first.str("id"))
        assertEquals("true", first.str("help"))
    }

    @Test
    fun messagesReachOnlyMembersAndNewcomersGetRecentHistory() {
        val a = registered("ana")
        val b = registered("leo")
        a.say("ayuda", "/crear #Fotos de Ana")
        assertEquals(listOf("fotos-de-ana"), created)
        a.say("fotos-de-ana", "hola")
        a.say("fotos-de-ana", "/me saluda")
        b.join("#fotos-de-ana")
        a.say("fotos-de-ana", "ya estás")
        b.say("fotos-de-ana", "sí")
        assertEquals(listOf("ana> hola", "ana> saluda", "ana> ya estás", "leo> sí"), a.texts("fotos-de-ana"))
        // Historial reciente, solo en memoria: Leo ve lo que se dijo antes de entrar.
        val history = b.last("joined")!!["history"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("hola", "saluda"), history.map { it.str("text") })
        assertEquals("me", history[1].str("kind"))
        assertEquals(listOf("ana> ya estás", "leo> sí"), b.texts("fotos-de-ana"))
        val outsider = registered("eva")
        assertTrue(outsider.texts("fotos-de-ana").isEmpty())
        outsider.say("fotos-de-ana", "intruso")
        assertNotNull(outsider.last("error"))
    }

    @Test
    fun historyKeepsOnlyTheLastMessagesAndDiesWithTheRoom() {
        val small = ChatHub(limits = ChatLimits(historyPerRoom = 3, burst = 100), clock = { now })
        val inbox = mutableListOf<JsonObject>()
        val a = small.open(send = {
            inbox += Json.parseToJsonElement(it).jsonObject
            true
        }, close = {})
        a.receive("{\"t\":\"hello\",\"nick\":\"ana\"}")
        a.receive("{\"t\":\"say\",\"room\":\"ayuda\",\"text\":\"/crear #sala\"}")
        (1..5).forEach { a.receive("{\"t\":\"say\",\"room\":\"sala\",\"text\":\"m$it\"}") }
        val got = mutableListOf<JsonObject>()
        val b = small.open(send = {
            got += Json.parseToJsonElement(it).jsonObject
            true
        }, close = {})
        b.receive("{\"t\":\"hello\",\"nick\":\"leo\"}")
        b.receive("{\"t\":\"join\",\"room\":\"sala\"}")
        val joined = got.last { it.str("t") == "joined" }
        assertEquals(listOf("m3", "m4", "m5"), joined["history"]!!.jsonArray.map { it.jsonObject.str("text") })
        a.receive("{\"t\":\"say\",\"room\":\"sala\",\"text\":\"/cerrar\"}")
        a.receive("{\"t\":\"say\",\"room\":\"ayuda\",\"text\":\"/crear #sala\"}")
        b.receive("{\"t\":\"join\",\"room\":\"sala\"}")
        assertTrue(got.last { it.str("t") == "joined" }["history"]!!.jsonArray.isEmpty())
    }

    @Test
    fun nickColorIsChosenFromThePaletteAndTravelsWithMessages() {
        val a = Client()
        a.link.receive("{\"t\":\"hello\",\"nick\":\"ana\",\"color\":\"${Names.COLORS[3]}\"}")
        assertEquals(Names.COLORS[3], a.last("welcome")?.str("color"))
        a.say("ayuda", "/crear #sala")
        a.say("sala", "hola")
        assertEquals(Names.COLORS[3], a.last("msg")?.str("color"))
        // Un color fuera de la paleta no se acepta: se queda el que tenía.
        a.link.receive("{\"t\":\"hello\",\"key\":\"${a.key}\",\"color\":\"#000000\"}")
        assertEquals(Names.COLORS[3], a.last("welcome")?.str("color"))
        a.link.receive("{\"t\":\"hello\",\"key\":\"${a.key}\",\"color\":\"${Names.COLORS[5]}\"}")
        assertEquals(Names.COLORS[5], a.last("welcome")?.str("color"))
        val members = a.last("members")!!["list"]!!.jsonArray.map { it.jsonObject }
        assertEquals(Names.COLORS[5], members.single().str("color"))
        // Sin elegir, cada nickname tiene uno fijo de la paleta.
        val b = registered("leo")
        assertTrue(b.last("welcome")?.str("color") in Names.COLORS)
    }

    @Test
    fun privateRoomsNeedAnInvitationAndStayHiddenFromOthers() {
        val ana = registered("ana")
        val leo = registered("leo")
        val eva = registered("eva")
        ana.say("ayuda", "/crear #secreta")
        ana.say("secreta", "/privada si")
        fun listed(c: Client) = c.last("rooms")!!["list"]!!.jsonArray.map { it.jsonObject.str("id") }
        assertTrue("secreta" in listed(ana))
        assertFalse("secreta" in listed(leo))
        leo.join("secreta")
        assertTrue(leo.last("error")!!.str("text")!!.contains("invitación"))
        ana.say("secreta", "/invitar")
        val invite = ana.last("invite")!!
        assertEquals("secreta", invite.str("room"))
        val code = invite.str("code")!!
        leo.link.receive("{\"t\":\"join\",\"room\":\"secreta\",\"code\":\"$code\"}")
        assertEquals("secreta", leo.last("joined")!!["room"]!!.jsonObject.str("id"))
        assertTrue("secreta" in listed(leo))
        // Leo ya está admitido: puede salir y volver sin código.
        leo.say("secreta", "/part")
        leo.join("secreta")
        assertEquals(2, leo.of("joined").size)
        // Un miembro normal no puede invitar; un código viejo deja de valer al renovarlo.
        leo.say("secreta", "/invitar")
        assertNotNull(leo.last("error"))
        ana.say("secreta", "/invitar nueva")
        eva.link.receive("{\"t\":\"join\",\"room\":\"secreta\",\"code\":\"$code\"}")
        assertTrue(eva.of("joined").isEmpty())
        eva.say("ayuda", "/join #secreta ${ana.last("invite")!!.str("code")}")
        assertEquals(1, eva.of("joined").size)
        // Expulsar quita la entrada: para volver hace falta otra invitación y deja de ver la sala.
        ana.say("secreta", "/kick leo")
        assertFalse("secreta" in listed(leo))
        leo.clear()
        leo.join("secreta")
        assertNull(leo.last("joined"))
    }

    @Test
    fun oneConnectionCannotFloodEntriesOrPasses() {
        val ana = registered("ana")
        ana.say("ayuda", "/crear sala")
        repeat(40) { ana.join("sala") }
        assertTrue(ana.of("error").any { it.str("text")!!.contains("rápido") })
        val bot = Client()
        listOf("uno", "dos", "tres", "cuatro").forEach { bot.hello(it) }
        assertEquals(3, bot.of("welcome").size)
        assertTrue(bot.last("error")!!.str("text")!!.contains("rápido"))
        // Con el tiempo se recupera.
        now += 30_000
        ana.clear()
        ana.join("sala")
        assertNotNull(ana.last("joined"))
    }

    @Test
    fun publicRoomInviteHasNoCode() {
        val ana = registered("ana")
        ana.say("ayuda", "/crear #fiesta")
        ana.say("fiesta", "/invitar")
        val invite = ana.last("invite")!!
        assertEquals("fiesta", invite.str("room"))
        assertNull(invite["code"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun whoLeavesOrDisconnectsStopsCounting() {
        val a = registered("ana")
        val b = registered("leo")
        a.say("ayuda", "/crear #sala")
        b.join("sala")
        fun count() = a.last("rooms")!!["list"]!!.jsonArray.map { it.jsonObject }.first { it.str("id") == "sala" }
            .str("count")
        assertEquals("2", count())
        b.say("sala", "/part")
        assertEquals("1", count())
        b.join("sala")
        assertEquals("2", count())
        b.link.closed()
        assertEquals("1", count())
        assertEquals(1, hub.onlineCount())
    }

    @Test
    fun helpRoomOnlyTalksToTheBot() {
        val a = registered("ana")
        val b = registered("leo")
        a.join("ayuda")
        b.join("ayuda")
        assertTrue(a.last("joined")!!["pinned"]!!.jsonArray.isNotEmpty())
        a.say("ayuda", "lento")
        a.say("ayuda", "hola a todos")
        assertTrue(b.of("msg").isEmpty())
        assertTrue(b.of("bot").isEmpty())
        val bots = a.of("bot")
        assertEquals("lento", bots[0]["links"]!!.jsonArray[0].jsonObject.str("page"))
        assertTrue(bots[1].str("text")!!.contains("/comandos"))
    }

    @Test
    fun onlyTheRoomOwnerAdministersIt() {
        val owner = registered("ana")
        val other = registered("leo")
        owner.say("ayuda", "/crear fiesta 10")
        other.join("fiesta")
        other.say("fiesta", "/topic mío")
        assertTrue(other.last("error")!!.str("text")!!.contains("host"))
        other.say("fiesta", "/kick ana")
        assertNotNull(other.last("error"))
        owner.say("fiesta", "/topic Bienvenidos")
        assertEquals("Bienvenidos", hub.roomList().first { it.id == "fiesta" }.topic)
        assertEquals(10, hub.roomList().first { it.id == "fiesta" }.capacity)
    }

    @Test
    fun serverOwnerCannotTouchOthersRooms() {
        val hostKey = hub.hostKey("verdu")
        val host = Client().also { it.hello(null, hostKey) }
        assertEquals("true", host.last("welcome")!!.str("serverOwner"))
        val ana = registered("ana")
        ana.say("ayuda", "/crear #suya")
        host.join("suya")
        host.say("suya", "/cerrar")
        assertNotNull(host.last("error"))
        assertTrue(hub.roomIds().contains("suya"))
    }

    @Test
    fun kickAndBan() {
        val owner = registered("ana")
        val leo = registered("leo")
        owner.say("ayuda", "/crear sala")
        leo.join("sala")
        owner.say("sala", "/kick leo")
        assertEquals("kick", leo.last("left")?.str("reason"))
        leo.join("sala")
        assertEquals("sala", leo.last("joined")!!["room"]!!.jsonObject.str("id"))
        owner.say("sala", "/ban leo")
        assertEquals("ban", leo.last("left")?.str("reason"))
        leo.clear()
        leo.join("sala")
        assertNull(leo.last("joined"))
        assertNotNull(leo.last("error"))
        owner.say("sala", "/unban leo")
        leo.join("sala")
        assertNotNull(leo.last("joined"))
    }

    @Test
    fun moderatorsCanKickButNotChangeSettings() {
        val owner = registered("ana")
        val mod = registered("leo")
        val eva = registered("eva")
        owner.say("ayuda", "/crear sala")
        mod.join("sala")
        eva.join("sala")
        owner.say("sala", "/mod leo")
        assertEquals(
            "mod",
            owner.last("members")!!["list"]!!.jsonArray.first {
                it.jsonObject.str("nick") == "leo"
            }.jsonObject.str("role"),
        )
        mod.say("sala", "/limit 3")
        assertNotNull(mod.last("error"))
        mod.say("sala", "/kick eva")
        assertEquals("kick", eva.last("left")?.str("reason"))
        mod.say("sala", "/kick ana")
        assertNotNull(owner.last("joined"))
        assertNull(owner.last("left"))
    }

    @Test
    fun capacityIsEnforced() {
        val owner = registered("ana")
        owner.say("ayuda", "/crear mini 2")
        registered("leo").join("mini")
        val third = registered("eva")
        third.join("mini")
        assertTrue(third.last("error")!!.str("text")!!.contains("llena"))
    }

    @Test
    fun closingRoomKicksEveryoneAndNotifies() {
        val owner = registered("ana")
        val leo = registered("leo")
        owner.say("ayuda", "/crear temporal")
        leo.join("temporal")
        owner.say("temporal", "/cerrar")
        assertEquals("closed", leo.last("left")?.str("reason"))
        assertEquals(listOf("temporal"), closed)
        assertFalse(hub.roomIds().contains("temporal"))
    }

    @Test
    fun uploadsToggleIsReported() {
        val owner = registered("ana")
        owner.say("ayuda", "/crear fotos")
        // 5b: las salas nuevas siguen el ajuste general del servidor (cerrado al empezar).
        assertFalse(hub.uploadsAllowed("fotos"))
        owner.say("fotos", "/subidas si")
        assertTrue(hub.uploadsAllowed("fotos"))
        assertEquals(true, uploads["fotos"])
        owner.say("fotos", "/subidas no")
        assertFalse(hub.uploadsAllowed("fotos"))
        assertEquals(false, uploads["fotos"])
    }

    @Test
    fun theRoomSettingBeatsTheServerDefaultBothWays() {
        val owner = registered("ana")
        owner.say("ayuda", "/crear abierta")
        owner.say("ayuda", "/crear cerrada")
        owner.say("ayuda", "/crear normal")
        owner.say("abierta", "/subidas si")
        owner.say("cerrada", "/subidas no")
        hub.setUploadsDefault(true)
        assertTrue(hub.uploadsAllowed("normal"))
        assertEquals(true, uploads["normal"])
        assertFalse("el propio cierra aunque el general abra", hub.uploadsAllowed("cerrada"))
        hub.setUploadsDefault(false)
        assertFalse(hub.uploadsAllowed("normal"))
        assertTrue("el propio abre aunque el general cierre", hub.uploadsAllowed("abierta"))
        assertFalse("#ayuda nunca admite subidas", hub.uploadsAllowed("ayuda"))
        // La lista dice si el ajuste es propio o el general; /subidas general lo devuelve.
        fun listed(id: String) = owner.last("rooms")!!["list"]!!.jsonArray
            .map { it.jsonObject }.first { it.str("id") == id }
        assertEquals("true", listed("abierta").str("uploadsOwn"))
        assertEquals("false", listed("normal").str("uploadsOwn"))
        owner.say("abierta", "/subidas general")
        assertFalse(hub.uploadsAllowed("abierta"))
        assertEquals("false", listed("abierta").str("uploadsOwn"))
        assertTrue(owner.of("notice").any { "ajuste general del servidor" in it.str("text").orEmpty() })
        // El relevo se lleva el general y los propios.
        hub.setUploadsDefault(true)
        val fresh = ChatHub().also { assertTrue(it.restore(hub.snapshot())) }
        assertTrue(fresh.uploadsDefault())
        assertTrue(fresh.uploadsAllowed("abierta"))
        assertFalse(fresh.uploadsAllowed("cerrada"))
        assertTrue(fresh.uploadsAllowed("normal"))
    }

    @Test
    fun roomCreationCanBeDisabledExceptForServerOwner() {
        hub.setAllowRooms(false)
        val ana = registered("ana")
        ana.say("ayuda", "/crear nueva")
        assertNotNull(ana.last("error"))
        val host = Client().also { it.hello(null, hub.hostKey("verdu")) }
        host.say("ayuda", "/crear delhost")
        assertTrue(hub.roomIds().contains("delhost"))
    }

    @Test
    fun rateLimitStopsFloods() {
        val a = registered("ana")
        a.say("ayuda", "/crear sala")
        a.clear()
        repeat(20) { a.say("sala", "spam $it") }
        assertEquals(5, a.texts("sala").size)
        now += 3_000
        a.say("sala", "otra vez")
        assertEquals(6, a.texts("sala").size)
    }

    @Test
    fun privateMessagesGoOnlyToTarget() {
        val a = registered("ana")
        val b = registered("leo")
        val c = registered("eva")
        a.say("ayuda", "/msg leo secreto")
        assertEquals("secreto", b.last("pm")?.str("text"))
        assertEquals("ana", b.last("pm")?.str("from"))
        assertNotNull(a.last("pm"))
        assertNull(c.last("pm"))
    }

    @Test
    fun privateMessagesCanTargetAnIdAndCarryBothIds() {
        val a = registered("ana")
        val b = registered("leo")
        val leoId = b.last("welcome")!!.str("id")!!
        a.say("ayuda", "/msg {@$leoId} hola")
        val pm = b.last("pm")!!
        assertEquals("hola", pm.str("text"))
        assertEquals(leoId, pm.str("toId"))
        assertEquals(a.last("welcome")!!.str("id"), pm.str("fromId"))
    }

    @Test
    fun meActionsAndControlCharacters() {
        val a = registered("ana")
        a.say("ayuda", "/crear sala")
        a.say("sala", "/me baila")
        assertEquals("me", a.last("msg")?.str("kind"))
        a.say("sala", "linea\\nsegunda\\u202e")
        assertEquals("linea\nsegunda", a.last("msg")?.str("text"))
    }

    @Test
    fun slowConnectionsAreClosed() {
        val a = registered("ana")
        val b = registered("leo")
        a.say("ayuda", "/crear sala")
        b.join("sala")
        b.accept = false
        a.say("sala", "hola")
        assertTrue(b.closedByServer)
        assertEquals(1, hub.onlineCount())
    }

    @Test
    fun disconnectAnnouncesAndRenameUpdates() {
        val a = registered("ana")
        val b = registered("leo")
        a.say("ayuda", "/crear sala")
        b.join("sala")
        b.say("sala", "/nick leon")
        assertEquals("leon", b.nick)
        assertTrue(a.of("notice").any { it.str("text") == "leo ahora es leon." })
        b.link.closed()
        assertTrue(a.of("notice").any { it.str("text") == "leon se ha ido." })
    }

    @Test
    fun garbageIsIgnored() {
        val a = registered("ana")
        a.link.receive("no es json")
        a.link.receive("{\"t\":\"desconocido\"}")
        a.link.receive("x".repeat(10_000))
        assertEquals(3, a.of("error").size)
    }

    @Test
    fun shutdownForgetsEverything() {
        val a = registered("ana")
        a.say("ayuda", "/crear sala")
        hub.shutdown()
        assertTrue(a.closedByServer)
        assertEquals(listOf("sala"), closed)
        assertEquals(0, hub.onlineCount())
    }

    @Test
    fun aReconnectedPageIsStillInItsRoomWhenItSpeaks() {
        val ana = registered("ana")
        ana.say("ayuda", "/crear #fiesta")
        val id = ana.last("welcome")!!.str("id")!!
        assertTrue(hub.isPresent(id, "fiesta"))
        // Conexión nueva de la misma persona (la vieja aún no se ha dado por caída): habla sin
        // haber vuelto a entrar y el mensaje llega.
        val again = Client()
        again.hello(null, ana.key)
        again.say("fiesta", "sigo aqui")
        assertTrue(again.of("error").isEmpty())
        assertEquals(listOf("ana> sigo aqui"), again.texts("fiesta"))
        ana.link.closed()
        assertTrue(hub.isPresent(id, "fiesta"))
        assertFalse(hub.isPresent("otro-id", "fiesta"))
    }

    /** Un `say` con [ref], escrito con el JSON de verdad para que los saltos de línea viajen escapados. */
    private fun Client.sayWith(room: String, text: String, ref: String? = null) = link.receive(
        buildJsonObject {
            put("t", "say")
            put("room", room)
            put("text", text)
            if (ref != null) put("ref", ref)
        }.toString(),
    )

    @Test
    fun rejectedMessageCarriesItsRef() {
        val a = registered("ana")
        a.say("ayuda", "/crear sala")
        a.clear()
        repeat(10) { a.sayWith("sala", "spam $it", ref = "m$it") }
        val errors = a.of("error")
        assertTrue(errors.isNotEmpty())
        assertTrue(errors.all { it.str("text")!!.contains("rápido") && it.str("ref")!!.startsWith("m") })
        assertEquals("m9", errors.last().str("ref"))
        // Una referencia que no cumple se ignora; sin ella el error sale como siempre.
        a.clear()
        a.sayWith("sala", "otra", ref = "no vale")
        assertNull(a.last("error")!!["ref"])
        a.clear()
        a.sayWith("sala", "x".repeat(1_000), ref = "largo")
        assertEquals("largo", a.last("error")!!.str("ref"))
    }

    @Test
    fun commandWithLineBreakIsOneLine() {
        val a = registered("ana")
        a.sayWith("ayuda", "/crear\nsegunda")
        assertEquals(listOf("segunda"), created)
    }

    @Test
    fun twoLineMessageKeepsItsLineBreak() {
        val a = registered("ana")
        a.say("ayuda", "/crear sala")
        a.sayWith("sala", "hola\r\nque tal")
        assertEquals(listOf("ana> hola\nque tal"), a.texts("sala"))
        val b = registered("leo")
        b.join("sala")
        val history = b.last("joined")!!["history"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("hola\nque tal"), history.map { it.str("text") })
    }

    /** El «me» de cada persona en la lista de una sala; null si no lo tiene. */
    private fun Client.meOf(nick: String): String? = last("members")!!["list"]!!.jsonArray
        .map { it.jsonObject }.first { it.str("nick") == nick }.str("me")

    private fun Client.me(text: String) = link.receive(
        buildJsonObject {
            put("t", "me")
            put("text", text)
        }.toString(),
    )

    @Test
    fun meIsSharedWithTheRoomCleanedAndClearedWhenEmpty() {
        val ana = registered("ana")
        ana.say("ayuda", "/crear #sala")
        val leo = registered("leo").also { it.join("sala") }
        ana.me("me gustan los gatos")
        assertEquals("me gustan los gatos", leo.meOf("ana"))
        assertEquals("me gustan los gatos", ana.meOf("ana"))
        assertNull(leo.meOf("leo"))
        // Sin saltos ni caracteres de control, y como mucho 80.
        ana.me("  hola\nque\u0007tal  ")
        assertEquals("hola que tal", leo.meOf("ana"))
        ana.me("x".repeat(200))
        assertEquals("x".repeat(Names.ME_MAX), leo.meOf("ana"))
        // Vacío lo borra: la clave ni aparece.
        ana.me("")
        val anaEntry = leo.last("members")!!["list"]!!.jsonArray.map { it.jsonObject }.first { it.str("nick") == "ana" }
        assertFalse(anaEntry.containsKey("me"))
        // Sin pase no se hace nada.
        val nobody = Client()
        nobody.me("hola")
        assertEquals("missing", nobody.last("need_nick")?.str("reason"))
    }

    @Test
    fun meTravelsInWelcomeHelloAndRelay() {
        val ana = Client()
        ana.link.receive("{\"t\":\"hello\",\"nick\":\"ana\",\"me\":\"hola\\nsoy ana\"}")
        assertEquals("hola soy ana", ana.last("welcome")?.str("me"))
        // Un hello sin «me» conserva el que había; con «me» lo cambia.
        ana.hello(null, ana.key)
        assertEquals("hola soy ana", ana.last("welcome")?.str("me"))
        ana.link.receive("{\"t\":\"hello\",\"key\":\"${ana.key}\",\"me\":\"otra cosa\"}")
        assertEquals("otra cosa", ana.last("welcome")?.str("me"))
        ana.say("ayuda", "/crear #sala")
        assertEquals("otra cosa", ana.meOf("ana"))
        // Sin «me», la bienvenida no trae la clave.
        val leo = registered("leo")
        assertFalse(leo.last("welcome")!!.containsKey("me"))
        // El relevo se lo lleva; las copias sin «me» siguen valiendo.
        val fresh = ChatHub().also { assertTrue(it.restore(hub.snapshot())) }
        val back = mutableListOf<JsonObject>()
        val link = fresh.open(send = {
            back += Json.parseToJsonElement(it).jsonObject
            true
        }, close = {})
        link.receive("{\"t\":\"hello\",\"key\":\"${ana.key}\"}")
        assertEquals("otra cosa", back.last { it.str("t") == "welcome" }.str("me"))
        link.receive("{\"t\":\"hello\",\"key\":\"${leo.key}\"}")
        assertFalse(back.last { it.str("t") == "welcome" }.containsKey("me"))
    }
}
