package io.github.verdux0.sendo.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Citas de archivos y menciones en los mensajes (v2). */
class ChatCitesTest {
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

        fun say(room: String, text: String) = link.receive(
            buildString {
                append("{\"t\":\"say\",\"room\":\"").append(room).append("\",\"text\":")
                append(Json.encodeToString(kotlinx.serialization.json.JsonPrimitive(text))).append('}')
            },
        )

        fun join(room: String) = link.receive("{\"t\":\"join\",\"room\":\"$room\"}")

        fun last(type: String) = inbox.last { it["t"]?.jsonPrimitive?.content == type }

        val id get() = last("welcome")["id"]!!.jsonPrimitive.content
    }

    private val photo = FileRef("abcdEFGH1234", "IMG_0042.jpg", "foto-1", "foto", "ana", "id-ana")

    private fun hub(name: String = "Fiesta") = ChatHub(
        serverName = name,
        files = { room, id -> if (room == "fotos" && id == photo.id) photo else null },
    )

    @Test
    fun aCitedFileTravelsWithItsDetails() {
        val hub = hub()
        val ana = User(hub, "ana")
        ana.say("ayuda", "/crear fotos")
        ana.say("fotos", "mira {f:${photo.id}} y {f:noexiste1}")
        val msg = ana.last("msg")
        val files = msg["files"]!!.jsonArray
        assertEquals(1, files.size)
        assertEquals("foto-1", files[0].jsonObject.str("label"))
        assertEquals("IMG_0042.jpg", files[0].jsonObject.str("name"))
        // El texto no cambia: la página pinta la cita y deja la otra marca como texto.
        assertTrue(msg.str("text")!!.contains("{f:noexiste1}"))
        // También en el historial y en la copia del relevo.
        val fresh = ChatHub().also { assertTrue(it.restore(hub.snapshot())) }
        val back = User(fresh, "leo")
        back.join("fotos")
        val h = back.last("joined")["history"]!!.jsonArray.single().jsonObject
        assertEquals("foto-1", h["files"]!!.jsonArray.single().jsonObject.str("label"))
    }

    @Test
    fun mentionsGoByIdAndFollowNickChanges() {
        val hub = hub()
        val ana = User(hub, "ana")
        val leo = User(hub, "leo")
        ana.say("ayuda", "/crear fotos")
        leo.join("fotos")
        val leoId = leo.id
        leo.say("fotos", "/nick leonardo")
        ana.say("fotos", "hola {@$leoId} y {@nadie1234}")
        val m = leo.last("msg")["mentions"]!!.jsonArray.single().jsonObject
        assertEquals(leoId, m.str("id"))
        assertEquals("leonardo", m.str("nick"))
    }

    @Test
    fun citesDoNotCrossTheBridge() {
        val a = hub("Fiesta").also { it.hostKey("dueño") }
        val b = ChatHub(serverName = "Casa").also { it.hostKey("dueño") }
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
        val ana = User(a, "ana")
        ana.say("ayuda", "/crear fotos")
        ana.say("fotos", "/puente si")
        b.createHostRoom("fotos")
        val leo = User(b, "leo")
        leo.join("fotos")
        ana.say("fotos", "mira {f:${photo.id}}, {@${ana.id}}")
        val got = leo.last("msg")
        assertEquals("mira [IMG_0042.jpg], @ana", got.str("text"))
        assertNull(got["files"])
    }
}
