package io.github.verdux0.sendo.core.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Módulos de un QR, listos para dibujar sin depender de Android (la interfaz los pinta).
 * Corrección de errores M y margen de 4 módulos, como pide el plan.
 */
class QrMatrix private constructor(val size: Int, private val dark: BooleanArray) {
    fun isDark(x: Int, y: Int): Boolean = dark[y * size + x]

    companion object {
        const val MARGIN = 4

        fun encode(text: String): QrMatrix {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to MARGIN,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            )
            val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
            val size = bits.width
            val dark = BooleanArray(size * size) { bits.get(it % size, it / size) }
            return QrMatrix(size, dark)
        }
    }
}
