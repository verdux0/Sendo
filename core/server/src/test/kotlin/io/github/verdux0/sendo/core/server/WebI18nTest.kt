package io.github.verdux0.sendo.core.server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebI18nTest {
    private val share = Share("tok123", 0)
    private val dictionary = WebI18n::class.java.getResourceAsStream("/web/i18n.js")!!
        .bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test
    fun everyPageCarriesTheTranslator() {
        val pages = listOf(
            ReceptorPage.render(share),
            ChatPages.app(share),
            ChatPages.help(share, "lento", null)!!,
            ChatPages.help(share, "salas", null)!!,
            ChatPages.help(share, "unirse", null)!!,
        )
        pages.forEach { page ->
            assertFalse(page.contains(WebI18n.MARK))
            assertTrue(page.contains("window.sendoI18n = "))
            assertFalse("sin archivos externos", page.contains("src=\"http"))
        }
    }

    @Test
    fun uploadErrorsHaveEnglish() {
        UploadRejection.entries.forEach { assertTrue(it.message, dictionary.contains("'${it.message}':")) }
    }
}
