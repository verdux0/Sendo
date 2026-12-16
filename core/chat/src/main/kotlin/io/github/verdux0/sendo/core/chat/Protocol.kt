package io.github.verdux0.sendo.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Mensajes del WebSocket `/ws/{token}` en JSON (C5-03). El campo `t` dice el tipo.
 *
 * Del navegador al servidor:
 * - `hello {key?, nick?, color?, me?}`: entrar con el pase guardado o registrar un nickname. Con el
 *   pase y otro nickname, color o «me», los cambia. Sin `me` se conserva el que hubiera.
 * - `me {text}`: la frase corta de la persona que se ve bajo su nombre en la lista; vacía la borra.
 * - `say {room, text, ref?}`: un mensaje o un comando (`/join #sala`, `/kick neo`…). Si el
 *   servidor rechaza ese mensaje, el error lleva el mismo `ref` para que la página sepa cuál fue.
 * - `join {room, code?}` y `part {room}`: lo mismo que `/join` y `/part`, para los botones. El
 *   código es la invitación de una sala privada.
 */
sealed interface ClientMessage {
    data class Hello(val key: String?, val nick: String?, val color: String? = null, val me: String? = null) :
        ClientMessage

    data class Me(val text: String) : ClientMessage

    data class Say(val room: String, val text: String, val ref: String? = null) : ClientMessage

    data class Join(val room: String, val code: String? = null) : ClientMessage

    data class Part(val room: String) : ClientMessage

    companion object {
        /** Tamaño máximo de un mensaje del navegador; lo que pase de aquí se descarta sin leerlo. */
        const val MAX_FRAME_CHARS = 4_096

        /** Referencia que pone la página a un mensaje: corta y sin nada que haya que escapar. */
        private val REF = Regex("[A-Za-z0-9_-]{1,32}")

        fun parse(text: String): ClientMessage? {
            if (text.length > MAX_FRAME_CHARS) return null
            val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            fun str(name: String): String? = runCatching { obj[name]?.jsonPrimitive?.contentOrNull }.getOrNull()
            return when (str("t")) {
                "hello" -> Hello(str("key"), str("nick"), str("color"), str("me"))
                "say" -> Say(str("room") ?: return null, str("text") ?: return null, str("ref")?.takeIf(REF::matches))
                "join" -> Join(str("room") ?: return null, str("code"))
                "part" -> Part(str("room") ?: return null)
                "me" -> Me(str("text") ?: return null)
                else -> null
            }
        }
    }
}

/** Rol de alguien en una sala. El host del servidor no aparece como tal: no se delata. */
enum class Role(val id: String) {
    OWNER("owner"),
    MOD("mod"),
    MEMBER("member"),
}

/** Lo que ve cualquiera de una sala en la lista. */
data class RoomInfo(
    val id: String,
    val topic: String,
    val ownerNick: String?,
    val count: Int,
    val capacity: Int,
    val help: Boolean,
    val uploads: Boolean,
    /** Solo se entra con invitación; solo la ven quienes ya están admitidos. */
    val private: Boolean = false,
    /** Comparte mensajes con las salas del mismo nombre de otras redes, por el puente (C5-09). */
    val bridged: Boolean = false,
    /** [uploads] sale del ajuste propio de la sala y no del general del servidor (5b). */
    val uploadsOwn: Boolean = false,
    /** Nombre del servidor unido del que es la sala (5b); null si es de este. */
    val origin: String? = null,
)

/**
 * Alguien en la lista de una sala. [id]: el de su pase, que no cambia aunque cambie de nickname
 * (v2: las menciones y «sus archivos» van por id). No es secreto: la clave del pase es otra.
 */
data class Member(val nick: String, val role: Role, val color: String, val id: String = "", val me: String = "")

/**
 * Un archivo citado en un mensaje (v2) con `{f:id}`. Se resuelve al decirlo, contra la biblioteca
 * de la sala: así todos ven lo mismo aunque el archivo cambie o desaparezca después.
 * [kind]: `foto`, `video`, `audio`, `documento` u `otro`. [auto]: el nombre lo puso el sistema o
 * una app (`IMG_20240612_093512.jpg`); entonces el chat enseña [label] y, si no, el nombre original.
 */
data class FileRef(
    val id: String,
    val name: String,
    val label: String,
    val kind: String,
    val by: String?,
    val byId: String?,
    val auto: Boolean = true,
)

/** Un pase visto desde fuera del chat (v2): id fijo y nickname de ahora. */
data class PassInfo(val id: String, val nick: String)

/**
 * Un mensaje del historial de una sala. Solo vive en la memoria del servidor: se borra al cerrar
 * la sala o al detener Sendo, y nunca se escribe en disco.
 */
data class Said(
    val from: String,
    val color: String,
    val text: String,
    val ts: Long,
    val action: Boolean,
    /** El pase de quien lo dijo (v2); null si vino por el puente de otra red. */
    val fromId: String? = null,
    /** Archivos citados con `{f:id}` que existían al decirlo (v2). */
    val files: List<FileRef> = emptyList(),
    /** Personas mencionadas con `{@id}`, con su nickname de ese momento (v2). */
    val mentions: List<PassInfo> = emptyList(),
)

/** Un enlace a una página de ayuda que sirve el propio servidor (`/ayuda/{token}/{page}`). */
data class HelpLink(val label: String, val page: String)

/** Una tarjeta fija arriba de #ayuda. */
data class Pinned(val title: String, val text: String, val link: HelpLink?)

/** Mensajes del servidor al navegador, ya en texto JSON. */
object Out {
    fun welcome(
        id: String,
        nick: String,
        key: String,
        color: String,
        server: String,
        canCreate: Boolean,
        serverOwner: Boolean,
        me: String = "",
    ): String = obj("welcome") {
        put("id", id)
        put("nick", nick)
        put("color", color)
        put("key", key)
        put("server", server)
        put("canCreate", canCreate)
        put("serverOwner", serverOwner)
        if (me.isNotEmpty()) put("me", me)
    }

    /** [reason]: `missing`, `invalid` o `unknown` (el pase guardado ya no existe). */
    fun needNick(reason: String): String = obj("need_nick") { put("reason", reason) }

    fun rooms(list: List<RoomInfo>, server: String, canCreate: Boolean): String = obj("rooms") {
        put("server", server)
        put("canCreate", canCreate)
        putJsonArray("list") { list.forEach { add(room(it)) } }
    }

    fun joined(
        info: RoomInfo,
        role: Role,
        members: List<Member>,
        pinned: List<Pinned>,
        history: List<Said> = emptyList(),
    ): String = obj("joined") {
        put("room", room(info))
        put("role", role.id)
        put("members", members(members))
        putJsonArray("history") {
            history.forEach { h ->
                addJsonObject { said(h) }
            }
        }
        putJsonArray("pinned") {
            pinned.forEach { p ->
                addJsonObject {
                    put("title", p.title)
                    put("text", p.text)
                    p.link?.let { put("link", link(it)) }
                }
            }
        }
    }

    fun members(room: String, members: List<Member>): String = obj("members") {
        put("room", room)
        put("list", members(members))
    }

    fun message(room: String, said: Said): String = obj("msg") {
        put("room", room)
        said(said)
    }

    /** Los campos de un mensaje, igual en directo que en el historial. */
    private fun JsonObjectBuilder.said(said: Said) {
        put("from", said.from)
        put("color", said.color)
        put("text", said.text)
        put("ts", said.ts)
        put("kind", if (said.action) "me" else "text")
        said.fromId?.let { put("fromId", it) }
        if (said.files.isNotEmpty()) put("files", files(said.files))
        if (said.mentions.isNotEmpty()) put("mentions", mentions(said.mentions))
    }

    fun mentions(list: List<PassInfo>): JsonArray = buildJsonArray {
        list.forEach { p ->
            addJsonObject {
                put("id", p.id)
                put("nick", p.nick)
            }
        }
    }

    fun files(list: List<FileRef>): JsonArray = buildJsonArray {
        list.forEach { f ->
            addJsonObject {
                put("id", f.id)
                put("name", f.name)
                put("label", f.label)
                put("kind", f.kind)
                put("auto", f.auto)
                f.by?.let { put("by", it) }
                f.byId?.let { put("byId", it) }
            }
        }
    }

    /** Mensaje privado (v2: con los ids, para el chat privado de la página, y el color de quien escribe). */
    fun private(from: PassInfo, to: PassInfo, color: String, text: String, ts: Long): String = obj("pm") {
        put("from", from.nick)
        put("fromId", from.id)
        put("to", to.nick)
        put("toId", to.id)
        put("color", color)
        put("text", text)
        put("ts", ts)
    }

    /** Aviso del sistema; en una sala si [room] no es null. */
    fun notice(room: String?, text: String): String = obj("notice") {
        room?.let { put("room", it) }
        put("text", text)
    }

    /** Respuesta del bot de #ayuda (o de `/comandos`), solo para quien preguntó. */
    fun bot(room: String, text: String, links: List<HelpLink> = emptyList()): String = obj("bot") {
        put("room", room)
        put("text", text)
        putJsonArray("links") { links.forEach { add(link(it)) } }
    }

    /** [reason]: `part`, `kick`, `ban` o `closed`. */
    fun left(room: String, reason: String): String = obj("left") {
        put("room", room)
        put("reason", reason)
    }

    /** [ref]: el del `say` rechazado, si lo traía. */
    fun error(text: String, ref: String? = null): String = obj("error") {
        put("text", text)
        if (ref != null) put("ref", ref)
    }

    /**
     * El servidor se apaga (R7-12). [state]: `closed` (no queda nadie con la app para seguir) o
     * `moving` (otro móvil toma el relevo; la página prueba las direcciones de [relay]).
     */
    fun serverEnd(state: String): String = obj("server") { put("state", state) }

    /** Direcciones (IP) de los móviles que tomarían el relevo, por orden de llegada (R7-12). */
    fun relay(hosts: List<String>): String = obj("relay") {
        putJsonArray("hosts") { hosts.forEach { add(JsonPrimitive(it)) } }
    }

    /**
     * Invitación a una sala, solo para quien la pidió: la página enseña su QR. Sin [code] es una
     * sala pública y el QR solo lleva a ella.
     */
    fun invite(room: String, code: String?): String = obj("invite") {
        put("room", room)
        put("code", code)
    }

    private fun room(r: RoomInfo): JsonObject = buildJsonObject {
        put("id", r.id)
        put("topic", r.topic)
        put("owner", r.ownerNick)
        put("count", r.count)
        put("cap", r.capacity)
        put("help", r.help)
        put("uploads", r.uploads)
        put("uploadsOwn", r.uploadsOwn)
        r.origin?.let { put("origin", it) }
        put("private", r.private)
        put("bridged", r.bridged)
    }

    /** Saludo entre servidores por el puente: dice cómo se llama este. */
    fun bridgeHello(server: String): String = obj("bhello") { put("server", server) }

    /** Las salas de este servidor que cruzan el puente (5b): id, tema y nickname de quien la creó. */
    fun bridgeRooms(list: List<Triple<String, String, String?>>): String = obj("brooms") {
        putJsonArray("rooms") {
            list.forEach { (id, topic, owner) ->
                addJsonObject {
                    put("id", id)
                    put("topic", topic)
                    owner?.let { put("owner", it) }
                }
            }
        }
    }

    /** Un mensaje de sala que cruza el puente. [id] evita que dé vueltas entre varios servidores. */
    fun bridgeMessage(id: String, room: String, server: String, said: Said): String = obj("bmsg") {
        put("id", id)
        put("room", room)
        put("server", server)
        put("from", said.from)
        put("color", said.color)
        put("text", said.text)
        put("kind", if (said.action) "me" else "text")
    }

    private fun members(list: List<Member>): JsonArray = buildJsonArray {
        list.forEach { m ->
            addJsonObject {
                put("id", m.id)
                put("nick", m.nick)
                put("role", m.role.id)
                put("color", m.color)
                // Solo si lo tiene, para no engordar la lista.
                if (m.me.isNotEmpty()) put("me", m.me)
            }
        }
    }

    private fun link(l: HelpLink): JsonObject = buildJsonObject {
        put("label", l.label)
        put("page", l.page)
    }

    private inline fun obj(type: String, block: JsonObjectBuilder.() -> Unit): String = buildJsonObject {
        put("t", type)
        block()
    }.toString()
}
