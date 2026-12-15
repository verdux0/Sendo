package io.github.verdux0.sendo.core.chat

/**
 * Bot de #ayuda (C5-16). En #ayuda nadie escribe a los demás: lo que escribes lo lee este bot y te
 * responde solo a ti. Los enlaces apuntan a páginas que sirve el propio servidor, sin internet.
 */
object HelpBot {
    const val ROOM = "ayuda"

    private val SLOW = HelpLink("¿Te va lenta la descarga?", "lento")
    private val JOIN = HelpLink("¿Quieres que otro se una?", "unirse")
    private val IRC = HelpLink("¿Cómo funcionan las salas?", "salas")

    val pinned: List<Pinned> = listOf(
        Pinned("¿Te va lenta la descarga?", "Mide tu velocidad y mira qué hacer.", SLOW),
        Pinned("¿Quieres que otro se una a la red?", "Los QR y los pasos, para enseñarlos.", JOIN),
        Pinned("¿Cómo funcionan las salas?", "Chat estilo IRC con su biblioteca de archivos.", IRC),
        Pinned("Comandos", "Escribe /comandos aquí o en cualquier sala.", null),
    )

    /** Lista de comandos, para `/comandos` en cualquier sala. */
    val commands: String = listOf(
        "/salas: ver las salas",
        "/join #sala: entrar en una sala",
        "/part: salir de la sala",
        "/crear #nombre [aforo]: crear una sala tuya (chat + archivos)",
        "/nick nombre: cambiar tu nickname",
        "/me acción: contar lo que haces",
        "/msg nick texto: mensaje privado",
        "/who: quién está en la sala",
        "Si la sala es tuya: /topic texto, /limit n, /kick nick, /ban nick, /unban nick, /mod nick, " +
            "/unmod nick, /subidas si|no|general, /privada si|no, /invitar, /puente si|no, /cerrar",
        "En #ayuda: /lento, /unirse, /salas",
    ).joinToString("\n")

    /** Respuesta a lo que alguien escribe en #ayuda. */
    fun answer(text: String): Reply {
        val word = text.trim().removePrefix("/").substringBefore(' ').lowercase()
        return when (word) {
            "comandos", "commands", "ayuda", "help" -> Reply(commands)

            "lento", "velocidad", "lenta", "slow", "speed" -> Reply("Abre la prueba de velocidad:", listOf(SLOW))

            "unirse", "unir", "qr", "red", "wifi", "share", "join" -> Reply(
                "Así se une alguien a la red:",
                listOf(JOIN),
            )

            "irc", "chat", "rooms" -> Reply("Así funcionan las salas:", listOf(IRC))

            else -> Reply("No te he entendido. Escribe /comandos para ver lo que puedo hacer.")
        }
    }

    data class Reply(val text: String, val links: List<HelpLink> = emptyList())
}
