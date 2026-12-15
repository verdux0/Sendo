package io.github.verdux0.sendo.core.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebEmojisTest {
    private val source = WebEmojis::class.java.getResourceAsStream("/web/emojis.js")!!
        .bufferedReader(Charsets.UTF_8).use { it.readText() }

    /** Las cadenas `t: '…'` de los combos, con los escapes de JavaScript ya resueltos. */
    private val combos: List<String> = Regex("""\bt: '((?:[^'\\]|\\.)*)'""").findAll(source)
        .map { it.groupValues[1].replace(Regex("""\\(.)"""), "$1") }
        .toList()

    @Test
    fun thereAreEnoughCombos() {
        assertTrue("combos: ${combos.size}", combos.size >= 100)
    }

    @Test
    fun combosAreShortSingleLinesWithoutDuplicates() {
        combos.forEach { combo ->
            val length = combo.codePointCount(0, combo.length)
            assertTrue("$combo: $length caracteres", length in 1..60)
            assertFalse(combo, combo.contains('\n') || combo.contains('\r'))
        }
        val repeated = combos.groupBy { it }.filterValues { it.size > 1 }.keys
        assertEquals(emptySet<String>(), repeated)
    }

    @Test
    fun combosHaveNoControlOrFormatCharacters() {
        combos.forEach { combo ->
            val points = combo.codePoints().toArray()
            points.forEachIndexed { i, cp ->
                val type = Character.getType(cp)
                if (cp == ZWJ) {
                    val joined = isSymbol(points.getOrNull(i - 1)) && isSymbol(points.getOrNull(i + 1))
                    assertTrue("U+200D suelto en $combo", joined)
                } else {
                    assertFalse("control en $combo", type == Character.CONTROL.toInt())
                    assertFalse("formato U+%04X en %s".format(cp, combo), type == Character.FORMAT.toInt())
                }
            }
        }
    }

    @Test
    fun scriptCannotBreakOutOfItsTag() {
        assertFalse(source.contains("</script", ignoreCase = true))
        assertFalse(source.contains("<!--"))
        assertTrue(source.contains("window.SENDO_EMOJIS = "))
    }

    @Test
    fun markIsReplacedByTheScript() {
        val page = WebEmojis.inline("<body>${WebEmojis.MARK}</body>")
        assertFalse(page.contains(WebEmojis.MARK))
        assertTrue(page.contains("window.SENDO_EMOJIS = "))
        assertTrue(page.endsWith("</script></body>"))
        val app = ChatPages.app(Share("tok123", 0))
        assertFalse(app.contains(WebEmojis.MARK))
        assertTrue(app.contains("window.SENDO_EMOJIS = "))
    }

    private fun isSymbol(cp: Int?): Boolean = cp != null &&
        (Character.getType(cp) == Character.OTHER_SYMBOL.toInt() || cp == VARIATION_SELECTOR)

    private companion object {
        const val ZWJ = 0x200D
        const val VARIATION_SELECTOR = 0xFE0F
    }
}
