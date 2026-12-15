package io.github.verdux0.sendo.core.server

/**
 * Panel de emojis y combos del chat. `web/emojis.js` se pega dentro de la página donde esta pone
 * `<!--{{EMOJIS}}-->`, igual que [WebI18n]: sin archivos externos, funciona sin internet.
 */
internal object WebEmojis {
    const val MARK = "<!--{{EMOJIS}}-->"

    private val script: String by lazy {
        val source = webResource("emojis.js")
        check(!source.contains("</script", ignoreCase = true)) { "emojis.js no puede cerrar el <script>" }
        "<script>\n" + source + "</script>"
    }

    fun inline(page: String): String = if (page.contains(MARK)) page.replace(MARK, script) else page
}
