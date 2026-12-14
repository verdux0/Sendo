package io.github.verdux0.sendo.core.server

/**
 * El chat visto desde el servidor (C5-03). El servidor no conoce las salas: solo pasa texto entre
 * el WebSocket y quien implemente esto (la sesión, con `core/chat`).
 */
interface ChatGateway {
    /**
     * Una conexión nueva. [send] no bloquea: devuelve false si la conexión va tan lenta que ya no
     * cabe nada. [close] la cierra desde el servidor.
     */
    fun open(send: (String) -> Boolean, close: () -> Unit): ChatConnection
}

interface ChatConnection {
    fun receive(text: String)

    fun closed()
}

/** Datos para la página de ayuda «¿Quieres que otro se una?». Los QR ya vienen como SVG. */
data class JoinInfo(
    val ssid: String?,
    val passphrase: String?,
    val wifiQrSvg: String?,
    val linkQrSvg: String,
    val link: String,
)

/**
 * Lo que la sesión añade al servidor de archivos: el chat, una biblioteca por sala y los datos de
 * ayuda. Con los valores por defecto el servidor se comporta como antes de la 1.1.
 */
data class ServerExtras(
    val chat: ChatGateway? = null,
    /** Biblioteca de una sala; null o vacío es la sala principal. */
    val roomLibrary: (String) -> SharedLibrary? = { null },
    /** Se pide cuando alguien abre la ayuda para unirse; null si aún no hay datos. */
    val joinInfo: () -> JoinInfo? = { null },
    /** Dibuja un QR como SVG (C5-08); el servidor no conoce el módulo de QR. */
    val qrSvg: (String) -> String? = { null },
    /** Otros servidores Sendo de la misma red (C5-18), encontrados por la app. */
    val directory: () -> Directory = { Directory() },
    /**
     * Lo mínimo para que otra app Sendo encuentre este servidor sin mDNS (R7-06), en `GET /sendo`.
     * Es lo mismo que ya va en el anuncio mDNS. Null: la ruta responde 404.
     */
    val beacon: () -> Beacon? = { null },
    /**
     * Relevo (R7-12), en `POST /relevo/{token}`: otra app de la red se apunta para tomar el relevo
     * y recibe la copia del chat. Recibe el cuerpo (JSON corto) y la IP de quien llama. Null: 404.
     */
    val relay: (body: String, remoteIp: String) -> String? = { _, _ -> null },
    /** El pase del chat con esa clave (v2): para saber de quién es una subida. Null si no hay. */
    val passOf: (key: String) -> PassRef? = { null },
    /** El pase del chat con ese nickname (v2): para lo compartido por referencia desde la app. */
    val passNamed: (nick: String) -> PassRef? = { null },
    /** El pase con el que este móvil entra en su chat: el autor de sus propios archivos (v2). */
    val hostPass: () -> PassRef? = { null },
)

/** Alguien del chat, visto por el servidor de archivos (v2): su id fijo y su nickname de ahora. */
data class PassRef(val id: String, val nick: String)

/** Lo que dice `GET /sendo` (R7-06): nombre, ruta de entrada y cuándo arrancó. */
data class Beacon(val name: String, val path: String, val since: Long)

/** Otro servidor Sendo en la misma red. [link] es su enlace de entrada (`http://ip:puerto/s/…`). */
data class PeerServer(val name: String, val link: String)

/**
 * Lo que se sabe de la red: los demás servidores y quién tiene la #ayuda. Solo hay una #ayuda por
 * red, la del servidor más antiguo; [helpAt] es su enlace, o null si la tiene este servidor.
 */
data class Directory(val peers: List<PeerServer> = emptyList(), val helpAt: String? = null)
