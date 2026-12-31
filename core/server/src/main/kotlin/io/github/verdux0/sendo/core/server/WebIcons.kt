package io.github.verdux0.sendo.core.server

/**
 * Iconos de tipos de archivo (v2). `web/iconos.js` se pega dentro de la página donde esta pone
 * `<!--{{ICONOS}}-->`, igual que [WebEmojis]: sin archivos externos, funciona sin internet.
 */
internal object WebIcons {
    const val MARK = "<!--{{ICONOS}}-->"

    private val script: String by lazy {
        val source = webResource("iconos.js")
        check(!source.contains("</script", ignoreCase = true)) { "iconos.js no puede cerrar el <script>" }
        "<script>\n" + source + "</script>"
    }

    fun inline(page: String): String = if (page.contains(MARK)) page.replace(MARK, script) else page
}
