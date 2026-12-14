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

/** Relevo (R7-12): la copia del chat pasa a otro hub y las páginas entran con su pase de siempre. */
class ChatRelayTest {
    private class Client(hub: ChatHub) {
        val inbox = mutableListOf<JsonObject>()
        val link = hub.open(send = {
            inbox += Json.parseToJsonElement(it).jsonObject
            true
        }, close = {})

        fun hello(nick: String?, key: String? = null) {
            val fields =
                listOfNotNull("\"t\":\"hello\"", nick?.let { "\"nick\":\"$it\"" }, key?.let { "\"key\":\"$it\"" })
            link.receive("{" + fields.joinToString(",") + "}")
        }

        fun say(room: String, text: String) = link.receive("{\"t\":\"say\",\"room\":\"$room\",\"text\":\"$text\"}")

        fun join(room: String) = link.receive("{\"t\":\"join\",\"room\":\"$room\"}")

        fun last(type: String) = inbox.lastOrNull { it.str("t") == type }

        val key get() = last("welcome")?.str("key")
    }

    @Test
    fun snapshotCarriesRoomsPassesRolesAndHistory() {
        val old = ChatHub(serverName = "Fiesta")
        val owner = Client(old).apply { hello(null, old.hostKey("dueño")) }
        val ana = Client(old).apply { hello("ana") }
        val leo = Client(old).apply { hello("leo") }
        ana.say("ayuda", "/crear fotos")
        leo.join("fotos")
        ana.say("fotos", "/mod leo")
        ana.say("fotos", "hola")
        val copy = old.snapshot()

        val created = mutableListOf<String>()
        val fresh = ChatHub(
            listener = object : ChatListener {
                override fun roomCreated(roomId: String) {
                    created += roomId
                }
            },
        )
        assertTrue(fresh.restore(copy))
        assertEquals(listOf("fotos"), created)

        // Ana entra en el nuevo servidor con su pase de siempre: mismo nickname, sigue siendo dueña.
        val ana2 = Client(fresh).apply { hello(null, ana.key) }
        assertEquals("ana", ana2.last("welcome")!!.str("nick"))
        assertEquals("false", ana2.last("welcome")!!.str("serverOwner"))
        ana2.join("fotos")
        val joined = ana2.last("joined")!!
        assertEquals("owner", joined.str("role"))
        assertEquals(listOf("hola"), joined["history"]!!.jsonArray.map { it.jsonObject.str("text") })

        // Leo toma el relevo: sirve, pero sigue con su pase normal y sin poderes (v2).
        assertEquals(leo.key, fresh.memberKey("leo"))
        val leo2 = Client(fresh).apply { hello(null, fresh.memberKey("leo")) }
        assertEquals("false", leo2.last("welcome")!!.str("serverOwner"))
        assertEquals("Fiesta", leo2.last("rooms")!!.str("server"))

        // El dueño vuelve con su pase y tiene sus poderes.
        assertEquals("dueño", fresh.ownerNick())
        val back = Client(fresh).apply { hello(null, owner.key) }
        assertEquals("true", back.last("welcome")!!.str("serverOwner"))
        // Alguien nuevo que sirve sin estar en la copia recibe un pase normal.
        assertTrue(fresh.memberKey("nuevo") != owner.key)
    }

    @Test
    fun peopleAndMessagesCarryTheStablePassId() {
        val hub = ChatHub()
        val ana = Client(hub).apply { hello("ana") }
        val id = ana.last("welcome")!!.str("id")!!
        ana.say("ayuda", "/crear fotos")
        ana.say("fotos", "hola")
        assertEquals(id, ana.last("msg")!!.str("fromId"))
        assertEquals(id, ana.last("joined")!!["members"]!!.jsonArray.single().jsonObject.str("id"))
        // Cambiar de nickname no cambia el id.
        ana.say("fotos", "/nick anita")
        assertEquals(id, ana.last("welcome")!!.str("id"))
        assertEquals(PassInfo(id, "anita"), hub.passOf(ana.key!!))
        assertEquals(id, hub.passNamed("ANITA")!!.id)
        // El id viaja en la copia del relevo.
        val fresh = ChatHub().also { assertTrue(it.restore(hub.snapshot())) }
        val back = Client(fresh).apply { hello(null, ana.key) }
        back.join("fotos")
        assertEquals(id, back.last("joined")!!["history"]!!.jsonArray.single().jsonObject.str("fromId"))
    }

    @Test
    fun aBrokenSnapshotIsRejected() {
        assertFalse(ChatHub().restore("no es json"))
    }

    @Test
    fun pagesLearnTheRelayListAndTheEnd() {
        val hub = ChatHub()
        val ana = Client(hub).apply { hello("ana") }
        hub.setRelayHosts(listOf("192.168.1.20"))
        assertEquals("192.168.1.20", ana.last("relay")!!["hosts"]!!.jsonArray.single().jsonPrimitive.content)
        // Quien llega después también recibe la lista.
        val leo = Client(hub).apply { hello("leo") }
        assertEquals(1, leo.last("relay")!!["hosts"]!!.jsonArray.size)
        assertTrue(hub.isOnline("leo"))
        assertFalse(hub.isOnline("nadie"))
        hub.announceEnd(moving = false)
        assertEquals("closed", ana.last("server")!!.str("state"))
    }

    private companion object {
        fun JsonObject.str(name: String) = this[name]?.jsonPrimitive?.content
    }
}
