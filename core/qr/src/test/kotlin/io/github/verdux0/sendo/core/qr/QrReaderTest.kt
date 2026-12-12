package io.github.verdux0.sendo.core.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Lectura en vivo (1.4): un fotograma de cámara es solo brillo, con filas más anchas que la imagen. */
class QrReaderTest {
    private val link = "http://192.168.1.20:8080/s/AbCdEfGhIjKlMnOpQrStUv"

    /** Pinta el QR en gris sobre un fondo, con relleno al final de cada fila como hace la cámara. */
    private fun frame(text: String?, width: Int, height: Int, stride: Int, scale: Int): ByteArray {
        val luma = ByteArray(stride * height) { 200.toByte() }
        if (text == null) return luma
        val qr = QrMatrix.encode(text)
        val left = (width - qr.size * scale) / 2
        val top = (height - qr.size * scale) / 2
        for (y in 0 until qr.size * scale) {
            for (x in 0 until qr.size * scale) {
                val dark = qr.isDark(x / scale, y / scale)
                luma[(top + y) * stride + left + x] = (if (dark) 20 else 235).toByte()
            }
        }
        return luma
    }

    @Test
    fun readsAQrFromACameraFrameWithRowPadding() {
        val luma = frame(link, width = 640, height = 480, stride = 704, scale = 8)
        assertEquals(link, QrReader.decodeLuminance(luma, 704, 640, 480))
    }

    @Test
    fun anEmptyFrameHasNoQr() {
        assertNull(QrReader.decodeLuminance(frame(null, 320, 240, 320, 1), 320, 320, 240))
    }
}
