package io.github.verdux0.sendo.core.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceptorPageTest {
    @Test
    fun pageCarriesTokenButNoFileData() {
        val page = ReceptorPage.render(Share("tok123", 0))
        assertTrue(page.contains("'tok123'"))
        assertFalse(page.contains("{{TOKEN}}"))
    }

    @Test
    fun filesJsonEscapesAndShowsOwners() {
        val library = SharedLibrary()
        library.add(InMemoryFile("<b>\"hola\".txt", ByteArray(3), "text/plain"))
        library.add(InMemoryFile("foto.jpg", ByteArray(5), "image/jpeg"), Owner.Visitor("neo"))
        val json = ReceptorPage.filesJson(library)
        assertTrue(json, json.contains("\"name\":\"<b>\\\"hola\\\".txt\""))
        assertTrue(json, json.contains("\"kind\":\"documento\""))
        assertTrue(json, json.contains("\"owner\":\"host\""))
        assertTrue(json, json.contains("\"owner\":\"visitor\",\"ownerName\":\"neo\""))
        assertTrue(json, json.contains("\"kind\":\"foto\""))
        assertTrue(json, json.startsWith("{\"uploadsAllowed\":false"))
    }

    @Test
    fun inlineDisposition() {
        assertTrue(ReceptorPage.contentDisposition("a.jpg", inline = true).startsWith("inline;"))
    }

    @Test
    fun contentDispositionHasAsciiFallbackAndUtf8() {
        assertEquals(
            "attachment; filename=\"Foto_n.jpg\"; filename*=UTF-8''Foto%C3%B1n.jpg",
            ReceptorPage.contentDisposition("Fotoñn.jpg"),
        )
    }

    @Test
    fun humanSizes() {
        assertEquals("512 B", ReceptorPage.humanSize(512))
        assertEquals("1,5 KB", ReceptorPage.humanSize(1536))
        assertEquals("2,0 GB", ReceptorPage.humanSize(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun jsonEscapesQuotes() {
        assertEquals("a\\\"b", ReceptorPage.json("a\"b"))
    }
}
