package io.github.verdux0.sendo.core.server

/**
 * Inglés de las páginas web (1.4). `web/i18n.js` se pega dentro de cada página donde esta pone
 * `<!--{{I18N}}-->`: así no hay archivos externos y el navegador elige el idioma solo.
 */
internal object WebI18n {
    const val MARK = "<!--{{I18N}}-->"

    private val script: String by lazy {
        val js = WebI18n::class.java.getResourceAsStream("/web/i18n.js")
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            ?: error("Falta el recurso web/i18n.js")
        "<script>\n$js</script>"
    }

    fun inline(page: String): String = page.replace(MARK, script)
}
