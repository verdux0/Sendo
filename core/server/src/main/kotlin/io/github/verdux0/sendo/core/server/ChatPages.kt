package io.github.verdux0.sendo.core.server

/** Páginas del chat (C5-04) y de ayuda (C5-16). Los datos variables se escapan; el resto es fijo. */
object ChatPages {
    private fun resource(name: String): String = WebIcons.inline(WebEmojis.inline(WebI18n.inline(webResource(name))))

    private val appTemplate by lazy { resource("sendo.html") }
    private val slowTemplate by lazy { resource("ayuda-lento.html") }
    private val joinTemplate by lazy { resource("ayuda-unirse.html") }
    private val roomsTemplate by lazy { resource("ayuda-salas.html") }

    /** La aplicación web: registro, salas y chat. Los mensajes llegan por WebSocket y se pintan con textContent. */
    fun app(share: Share, ports: List<Int> = emptyList()): String = appTemplate
        .replace("{{TOKEN}}", share.token)
        .replace("{{PORTS}}", ports.joinToString(","))

    /** Página de ayuda; null si no existe. */
    fun help(share: Share, page: String?, join: JoinInfo?): String? = when (page) {
        "lento" -> slowTemplate.replace("{{TOKEN}}", share.token)
        "salas" -> roomsTemplate.replace("{{TOKEN}}", share.token)
        "unirse" -> joinPage(share, join)
        else -> null
    }

    private fun joinPage(share: Share, join: JoinInfo?): String {
        val wifi = if (join?.wifiQrSvg != null) {
            buildString {
                append("<section class=\"step\"><h2>1. Conéctate a la Wi-Fi</h2>")
                append("<div class=\"qr\">").append(join.wifiQrSvg).append("</div>")
                join.ssid?.let { append("<p class=\"mono\">Red: ").append(ReceptorPage.html(it)).append("</p>") }
                join.passphrase?.let {
                    append("<p class=\"mono\">Contraseña: ").append(ReceptorPage.html(it)).append("</p>")
                }
                append("</section>")
            }
        } else {
            "<section class=\"step\"><h2>1. Conéctate a la misma Wi-Fi</h2>" +
                "<p>Pide el nombre y la contraseña de la red a quien la ha montado.</p></section>"
        }
        val link = if (join != null) {
            "<div class=\"qr\">" + join.linkQrSvg + "</div><p class=\"mono\">" + ReceptorPage.html(join.link) + "</p>"
        } else {
            ""
        }
        return joinTemplate
            .replace("{{TOKEN}}", share.token)
            .replace("{{WIFI}}", wifi)
            .replace("{{LINK}}", link)
    }
}
