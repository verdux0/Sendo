package io.github.verdux0.sendo.core.server

import java.io.ByteArrayInputStream
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadsTest {
    private val dir = Files.createTempDirectory("sendo-test").toFile()

    @Test
    fun fileNamesLoseRoutesAndDangerousCharacters() {
        assertEquals("passwd", Uploads.sanitizeFileName("../../etc/passwd"))
        assertEquals("foto.jpg", Uploads.sanitizeFileName("C:\\Users\\ana\\foto.jpg"))
        assertEquals("ab.txt", Uploads.sanitizeFileName("a\u0000b.txt"))
        assertEquals("oculto", Uploads.sanitizeFileName(".oculto"))
        assertEquals("a b.txt", Uploads.sanitizeFileName("a<>|b?.txt".replace("<>|", " ").replace("?", "")))
        assertNull(Uploads.sanitizeFileName("..."))
        assertNull(Uploads.sanitizeFileName(null))
        val long = Uploads.sanitizeFileName("x".repeat(300) + ".mp4")!!
        assertEquals(Uploads.MAX_NAME, long.length)
        assertTrue(long.endsWith(".mp4"))
    }

    @Test
    fun nicknamesAreTrimmedAndLimited() {
        assertEquals("neo", Uploads.sanitizeNick("  neo \n"))
        assertEquals("el elegido", Uploads.sanitizeNick("el   elegido"))
        assertEquals(Uploads.MAX_NICK, Uploads.sanitizeNick("n".repeat(50))!!.length)
        assertNull(Uploads.sanitizeNick("   "))
        assertNull(Uploads.sanitizeNick(null))
    }

    @Test
    fun targetsNeverOverwrite() {
        val first = Uploads.createTarget(dir, "foto.jpg")
        val second = Uploads.createTarget(dir, "foto.jpg")
        val third = Uploads.createTarget(dir, "foto.jpg")
        assertEquals(listOf("foto.jpg", "foto (2).jpg", "foto (3).jpg"), listOf(first, second, third).map { it.name })
    }

    @Test
    fun limitsUseTheSmallestAllowance() {
        val policy = UploadPolicy(dir, maxFileBytes = 1_000, maxTotalBytes = 5_000, minFreeBytes = 100)
        assertEquals(1_000, Uploads.allowance(policy, usedBytes = 0, freeBytes = 10_000))
        assertEquals(500, Uploads.allowance(policy, usedBytes = 4_500, freeBytes = 10_000))
        assertEquals(50, Uploads.allowance(policy, usedBytes = 0, freeBytes = 150))
        assertEquals(0, Uploads.allowance(policy, usedBytes = 0, freeBytes = 50))
        assertEquals(UploadRejection.TOO_LARGE, Uploads.check(policy, 1_001, 0, 10_000))
        assertEquals(UploadRejection.NO_SPACE, Uploads.check(policy, 600, 4_500, 10_000))
        assertNull(Uploads.check(policy, 1_000, 0, 10_000))
    }

    @Test
    fun copyStopsAndDeletesWhenTooLarge() {
        val target = Uploads.createTarget(dir, "g.bin")
        try {
            Uploads.copyLimited(ByteArrayInputStream(ByteArray(2_000)), target, 1_000)
            throw AssertionError("Debía fallar")
        } catch (_: UploadTooLargeException) {
            assertFalse(target.exists())
        }
        val ok = Uploads.createTarget(dir, "p.bin")
        assertEquals(1_000, Uploads.copyLimited(ByteArrayInputStream(ByteArray(1_000)), ok, 1_000))
    }

    @Test
    fun mimeFallsBackToExtension() {
        assertEquals("image/png", Uploads.mimeFor("a.png", "image/png"))
        assertEquals("image/jpeg", Uploads.mimeFor("a.jpg", "application/octet-stream"))
        assertEquals("application/octet-stream", Uploads.mimeFor("a.xyz123", null))
    }

    @Test
    fun kindsForFilters() {
        assertEquals(MediaKind.PHOTO, MediaKind.of("IMG_1.HEIC", "application/octet-stream"))
        assertEquals(MediaKind.VIDEO, MediaKind.of("v", "video/mp4"))
        assertEquals(MediaKind.AUDIO, MediaKind.of("nota.m4a", ""))
        assertEquals(MediaKind.DOCUMENT, MediaKind.of("factura.pdf", "application/pdf"))
        assertEquals(MediaKind.OTHER, MediaKind.of("app.apk", "application/vnd.android.package-archive"))
    }

    @Test
    fun libraryRemoveDeletesUploadsAndClearEmptiesFolder() {
        val library = SharedLibrary(UploadPolicy(dir))
        val stored = Uploads.createTarget(dir, "subida.txt").apply { writeText("x") }
        val upload = library.add(UploadedFile(stored, stored.name, "text/plain"), Owner.Visitor("neo"))
        val host = library.add(InMemoryFile("mio.txt", ByteArray(1)))
        assertEquals(1L, library.uploadedBytes())
        assertTrue(library.remove(upload.id))
        assertFalse(stored.exists())
        assertFalse(library.remove("nada"))
        Uploads.createTarget(dir, "otra.txt")
        library.setUploadsAllowed(true)
        library.clear()
        assertTrue(library.items.value.isEmpty())
        assertFalse(library.uploadsAllowed.value)
        assertEquals(0, dir.listFiles()!!.size)
        assertEquals("mio.txt", host.file.name)
    }

    @Test
    fun uploadsCannotBeAllowedWithoutFolder() {
        val library = SharedLibrary(uploadPolicy = null)
        library.setUploadsAllowed(true)
        assertFalse(library.uploadsAllowed.value)
    }
}
