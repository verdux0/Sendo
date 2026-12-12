package io.github.verdux0.sendo.core.qr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrMatrixTest {
    @Test
    fun hasQuietZoneAndFinderPattern() {
        val qr = QrMatrix.encode("http://192.168.1.20:8080/s/AbCdEfGhIjKlMnOpQrStUv")
        val m = QrMatrix.MARGIN
        // Al menos versión 1 (21 módulos) más los márgenes.
        assertTrue(qr.size >= 21 + 2 * m)
        // Margen en blanco.
        for (i in 0 until qr.size) {
            assertFalse(qr.isDark(i, 0))
            assertFalse(qr.isDark(0, i))
        }
        // Esquina del patrón de posición superior izquierdo: 7 módulos oscuros en la primera fila.
        for (i in 0 until 7) assertTrue(qr.isDark(m + i, m))
        assertFalse(qr.isDark(m + 7, m))
    }
}
