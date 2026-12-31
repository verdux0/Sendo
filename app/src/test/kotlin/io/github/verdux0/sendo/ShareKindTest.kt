package io.github.verdux0.sendo

import java.util.Calendar
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ShareKindTest {
    @Test
    fun `lee el tipo que manda la pagina`() {
        assertEquals(ShareKind.IMAGE, ShareKind.parse("image"))
        assertEquals(ShareKind.AUDIO, ShareKind.parse(" Audio "))
        assertEquals(ShareKind.CAMERA, ShareKind.parse("camera"))
        assertEquals(ShareKind.ANY, ShareKind.parse("any"))
    }

    @Test
    fun `lo desconocido o sin tipo es cualquiera`() {
        assertEquals(ShareKind.ANY, ShareKind.parse(null))
        assertEquals(ShareKind.ANY, ShareKind.parse(""))
        assertEquals(ShareKind.ANY, ShareKind.parse("video"))
    }

    @Test
    fun `cada tipo abre el selector con sus archivos`() {
        assertArrayEquals(arrayOf("image/*"), ShareKind.IMAGE.mimes)
        assertArrayEquals(arrayOf("audio/*"), ShareKind.AUDIO.mimes)
        assertArrayEquals(arrayOf("*/*"), ShareKind.ANY.mimes)
    }

    @Test
    fun `nombre de la foto con fecha y hora`() {
        val date = Calendar.getInstance().apply { set(2026, Calendar.MARCH, 5, 9, 7, 3) }.time
        assertEquals("IMG_20260305_090703.jpg", cameraFileName(date))
    }
}
