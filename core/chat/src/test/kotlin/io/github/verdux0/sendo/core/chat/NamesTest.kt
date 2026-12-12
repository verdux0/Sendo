package io.github.verdux0.sendo.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
