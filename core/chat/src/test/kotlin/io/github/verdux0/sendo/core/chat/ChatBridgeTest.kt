package io.github.verdux0.sendo.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Puente entre dos chats (C5-09): las salas enlazadas comparten mensajes, sin bucles. */
class ChatBridgeTest {
    private fun JsonObject.str(name: String) = this[name]?.jsonPrimitive?.content

    private class User(hub: ChatHub, nick: String) {
        val inbox = mutableListOf<JsonObject>()
        val link = hub.open(send = {
            inbox += Json.parseToJsonElement(it).jsonObject
            true
        }, close = {})

        init {
            link.receive("{\"t\":\"hello\",\"nick\":\"$nick\"}")
        }

        fun say(room: String, text: String) = link.receive("{\"t\":\"say\",\"room\":\"$room\",\"text\":\"$text\"}")

        fun join(room: String) = link.receive("{\"t\":\"join\",\"room\":\"$room\"}")

        fun texts(room: String) = inbox.filter {
            it["t"]?.jsonPrimitive?.content == "msg" &&
                it["room"]?.jsonPrimitive?.content == room
        }
            .map { it["from"]!!.jsonPrimitive.content + "> " + it["text"]!!.jsonPrimitive.content }
    }

    /** Une dos hubs como lo haría el transporte (Bluetooth), sin red. */
    private fun connect(a: ChatHub, b: ChatHub) {
        lateinit var toA: ChatLink
        lateinit var toB: ChatLink
        toA = a.attachBridge(send = {
            toB.receive(it)
            true
        }, close = {})
        toB = b.attachBridge(send = {
            toA.receive(it)
            true
        }, close = {})
        toA.receive(b.bridgeHello())
        toB.receive(a.bridgeHello())
    }

    private fun hub(name: String) = ChatHub(serverName = name).also { it.hostKey("dueño") }

    @Test
    fun bridgedRoomsShareMessagesBothWays() {
        val fiesta = hub("Fiesta")
        val casa = hub("Casa")
        fiesta.createHostRoom("general")
        casa.createHostRoom("general")
        connect(fiesta, casa)
        val ana = User(fiesta, "ana").also { it.join("general") }
        val leo = User(casa, "leo").also { it.join("general") }
        ana.say("general", "hola desde la fiesta")
        leo.say("general", "hola desde casa")
        assertEquals(listOf("ana> hola desde la fiesta", "leo@Casa> hola desde casa"), ana.texts("general"))
        assertEquals(listOf("ana@Fiesta> hola desde la fiesta", "leo> hola desde casa"), leo.texts("general"))
        // Quien entra después ve también lo que llegó por el puente.
        val eva = User(casa, "eva").also { it.join("general") }
        val history = eva.inbox.last {
            it.str("t") == "joined"
        }["history"]!!.jsonArray.map { it.jsonObject.str("from") }
        assertEquals(listOf("ana@Fiesta", "leo"), history)
    }

    @Test
    fun onlyRoomsWithTheBridgeOnAreShared() {
        val fiesta = hub("Fiesta")
        val casa = hub("Casa")
        connect(fiesta, casa)
        val ana = User(fiesta, "ana")
        val leo = User(casa, "leo")
        ana.say("ayuda", "/crear #fotos")
        leo.say("ayuda", "/crear #fotos")
        ana.say("fotos", "privado de momento")
        assertTrue(leo.texts("fotos").isEmpty())
        // Hacen falta los dos dueños: cada uno decide sobre su sala.
        ana.say("fotos", "/puente si")
        ana.say("fotos", "aún no")
        assertTrue(leo.texts("fotos").isEmpty())
        leo.say("fotos", "/puente si")
        ana.say("fotos", "ya sí")
        assertEquals(listOf("ana@Fiesta> ya sí"), leo.texts("fotos"))
        assertTrue(ana.inbox.last { it.str("t") == "rooms" }.toString().contains("\"bridged\":true"))
    }

    @Test
    fun threeLinkedServersDoNotLoop() {
        val a = hub("A")
        val b = hub("B")
        val c = hub("C")
        listOf(a, b, c).forEach { it.createHostRoom("general") }
        connect(a, b)
        connect(b, c)
        connect(c, a)
        val ua = User(a, "ana").also { it.join("general") }
        val uc = User(c, "cris").also { it.join("general") }
        ua.say("general", "una vez")
        assertEquals(listOf("ana@A> una vez"), uc.texts("general"))
        assertEquals(listOf("ana> una vez"), ua.texts("general"))
    }

    @Test
    fun garbageFromTheBridgeIsIgnored() {
        val fiesta = hub("Fiesta")
        fiesta.createHostRoom("general")
        val link = fiesta.attachBridge(send = { true }, close = {})
        val ana = User(fiesta, "ana").also { it.join("general") }
        link.receive("no es json")
        link.receive("{\"t\":\"bmsg\",\"id\":\"x\",\"room\":\"general\",\"from\":\"<b>\",\"text\":\"hola\"}")
        assertTrue(ana.texts("general").isEmpty())
    }

    @Test
    fun privateRoomsNeverCrossTheBridge() {
        val fiesta = hub("Fiesta")
        val casa = hub("Casa")
        connect(fiesta, casa)
        val ana = User(fiesta, "ana")
        val leo = User(casa, "leo")
        ana.say("ayuda", "/crear #secreta")
        leo.say("ayuda", "/crear #secreta")
        ana.say("secreta", "/puente si")
        leo.say("secreta", "/puente si")
        ana.say("secreta", "/privada si")
        ana.say("secreta", "solo aquí")
        assertTrue(leo.texts("secreta").isEmpty())
        ana.say("secreta", "/puente si")
        assertTrue(ana.inbox.last { it.str("t") == "error" }.str("text")!!.contains("privada"))
    }

    /**
     * Como el puente de verdad: cada lado manda primero su saludo y todo llega en orden. Devuelve
     * el corte de la unión (los dos lados se enteran).
     */
    private fun join(a: ChatHub, b: ChatHub): () -> Unit {
        val queue = ArrayDeque<() -> Unit>()
        var draining = false

        // Cola en orden, como un flujo de bytes: lo que se manda al recibir va detrás.
        fun deliver(step: () -> Unit) {
            queue.addLast(step)
            if (draining) return
            draining = true
            while (queue.isNotEmpty()) queue.removeFirst()()
            draining = false
        }
        lateinit var toA: ChatLink
        lateinit var toB: ChatLink
        toA = a.attachBridge(send = {
            deliver { toB.receive(it) }
            true
        }, close = {})
        toB = b.attachBridge(send = {
            deliver { toA.receive(it) }
            true
        }, close = {})
        deliver { toB.receive(a.bridgeHello()) }
        deliver { toA.receive(b.bridgeHello()) }
        return {
            toA.closed()
            toB.closed()
        }
    }

    /** Sin el freno de mensajes por persona: aquí una sola persona hace muchas cosas seguidas. */
    private fun busyHub(name: String) =
        ChatHub(serverName = name, limits = ChatLimits(burst = 100)).also { it.hostKey("dueño") }

    private fun roomsOf(user: User) = user.inbox.last {
        it.str("t") == "rooms"
    }["list"]!!.jsonArray.map { it.jsonObject }

    @Test
    fun sharedRoomsOfTheOtherServerAppearAndLeaveWithTheUnion() {
        val fiesta = busyHub("Fiesta")
        val casa = busyHub("Casa")
        fiesta.createHostRoom("general")
        casa.createHostRoom("general")
        val ana = User(fiesta, "ana")
        ana.say("ayuda", "/crear juegos")
        ana.say("juegos", "/puente si")
        ana.say("ayuda", "/crear secreta")
        val separate = join(fiesta, casa)
        val leo = User(casa, "leo")
        // En Casa sale #juegos, de Fiesta y de ana; #secreta no cruza.
        val juegos = roomsOf(leo).firstOrNull { it.str("id") == "juegos" }
        assertEquals("Fiesta", juegos?.str("origin"))
        assertEquals("ana@Fiesta", juegos?.str("owner"))
        assertTrue(roomsOf(leo).none { it.str("id") == "secreta" })
        assertTrue("#general es de cada uno", roomsOf(leo).first { it.str("id") == "general" }.str("origin") == null)
        // Lo que se dice en la copia llega a la sala de verdad, y al revés.
        leo.join("juegos")
        ana.join("juegos")
        leo.say("juegos", "hola desde casa")
        ana.say("juegos", "hola desde la fiesta")
        assertEquals(listOf("leo@Casa> hola desde casa", "ana> hola desde la fiesta"), ana.texts("juegos"))
        assertEquals(listOf("leo> hola desde casa", "ana@Fiesta> hola desde la fiesta"), leo.texts("juegos"))
        // Una sala que deja de cruzar el puente se va del otro lado.
        ana.say("ayuda", "/crear musica")
        ana.say("musica", "/puente si")
        assertTrue(roomsOf(leo).any { it.str("id") == "musica" })
        ana.say("musica", "/puente no")
        assertTrue(roomsOf(leo).none { it.str("id") == "musica" })
        // Separarse: #juegos se va de Casa; lo que Fiesta dijo en #general de Casa se queda.
        leo.join("general")
        ana.join("general")
        ana.say("general", "adios")
        separate()
        assertTrue(roomsOf(leo).none { it.str("id") == "juegos" })
        assertEquals("closed", leo.inbox.last { it.str("t") == "left" }.str("reason"))
        assertTrue(casa.snapshot().contains("ana@Fiesta"))
        assertTrue(fiesta.roomIds().contains("juegos"))
    }

    @Test
    fun roomsOfTheOtherServerNeverGoIntoTheRelayCopy() {
        val fiesta = busyHub("Fiesta")
        val casa = busyHub("Casa")
        User(fiesta, "ana").apply {
            say("ayuda", "/crear juegos")
            say("juegos", "/puente si")
        }
        join(fiesta, casa)
        assertTrue(casa.roomIds().contains("juegos"))
        assertFalse(casa.uploadsAllowed("juegos"))
        val copy = ChatHub().also { assertTrue(it.restore(casa.snapshot())) }
        assertFalse(copy.roomIds().contains("juegos"))
    }
}
