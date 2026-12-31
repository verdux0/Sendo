package io.github.verdux0.sendo.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NamesTest {
    @Test
    fun nicks() {
        assertEquals("neo", Names.cleanNick(" neo "))
        assertEquals("Álvaro_2", Names.cleanNick("Álvaro_2"))
        assertNull(Names.cleanNick("n"))
        assertNull(Names.cleanNick("_neo"))
        assertNull(Names.cleanNick("ne o"))
        assertNull(Names.cleanNick("Admin"))
        assertNull(Names.cleanNick("neo​"))
    }

    @Test
    fun roomIds() {
        assertEquals("fotos-de-ana", Names.roomId("#Fotos de Ana"))
        assertEquals("música", Names.roomId("  #Música  "))
        assertEquals("a-b", Names.roomId("a   b!!"))
        assertNull(Names.roomId("#"))
        assertNull(Names.roomId("x".repeat(25)))
    }

    @Test
    fun linesLoseControlCharacters() {
        assertEquals("a b", Names.cleanLine("a\nb", 10))
        assertEquals("abc", Names.cleanLine("abcdef", 3))
        assertEquals("ab", Names.cleanLine("a‮b", 10).replace(" ", ""))
    }

    @Test
    fun serverNamesBecomeLocalAddresses() {
        assertEquals("fiesta-de-ana", Names.hostLabel("Fiesta de Ana"))
        assertEquals("musica-y-cana", Names.hostLabel("  Música y Caña!! "))
        assertEquals("fiesta-", Names.typedHost("fiesta "))
        assertEquals("a-b", Names.typedHost("a__.b"))
        assertNull(Names.hostLabel("¡¡!!"))
        assertEquals(Names.SERVER_MAX, Names.typedHost("x".repeat(40)).length)
    }

    @Test
    fun messagesKeepLinesUpToALimit() {
        assertEquals("hola\nque tal", Names.cleanMessage("hola\nque tal", 100))
        assertEquals("a\nb\nc", Names.cleanMessage("a\r\nb\rc", 100))
        assertEquals("a\n\nb", Names.cleanMessage("\n\n a  \n\n\n\nb \n\n", 100))
        val twelve = (1..12).joinToString("\n") { "l$it" }
        val lines = Names.cleanMessage(twelve, 100).split('\n')
        assertEquals(Names.MESSAGE_LINES, lines.size)
        assertEquals("l8 l9 l10 l11 l12", lines.last())
        assertEquals("a b", Names.cleanMessage("a\tb", 100))
    }

    @Test
    fun messagesKeepComposedEmojis() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val heartOnFire = "\u2764\uFE0F\u200D\uD83D\uDD25"
        val scotland = "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC73\uDB40\uDC63\uDB40\uDC74\uDB40\uDC7F"
        val toned = "\uD83D\uDC4B\uD83C\uDFFD\u200D\u2642\uFE0F"
        listOf(family, heartOnFire, scotland, "hola $family y $scotland").forEach {
            assertEquals(it, Names.cleanMessage(it, 100))
        }
        assertEquals(toned, Names.cleanMessage(toned, 100))
    }

    @Test
    fun hiddenJoinersAndTagsAreRemoved() {
        assertFalse(Names.cleanMessage("ho\u200Dla", 100).contains('\u200D'))
        assertFalse(Names.cleanMessage("\u200D\uD83D\uDD25", 100).contains('\u200D'))
        // Etiquetas fuera de una bandera: texto escondido.
        assertEquals("ab", Names.cleanMessage("a\uDB40\uDC68\uDB40\uDC69b", 100).replace(" ", ""))
    }

    @Test
    fun cuttingAMessageNeverBreaksAnEmoji() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val scotland = "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC73\uDB40\uDC63\uDB40\uDC74\uDB40\uDC7F"
        for (max in 1..family.length + scotland.length + 1) {
            val out = Names.cleanMessage("a$family$scotland", max)
            assertTrue(out.length <= max)
            assertFalse(Character.isHighSurrogate(out.last()))
            out.forEachIndexed { i, c ->
                if (Character.isLowSurrogate(c)) assertTrue(i > 0 && Character.isHighSurrogate(out[i - 1]))
            }
            val last = out.codePointBefore(out.length)
            assertTrue(last != 0x200D && last != 0xFE0F && (last !in 0xE0020..0xE007E))
        }
    }

    @Test
    fun singleLinesStillLoseLineBreaks() {
        assertEquals("a b", Names.cleanLine("a\r\nb", 10).replace("  ", " "))
        assertFalse(Names.cleanLine("a\nb", 10).contains('\n'))
    }
}
