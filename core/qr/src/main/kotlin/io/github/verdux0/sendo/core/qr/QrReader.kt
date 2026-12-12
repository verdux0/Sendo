package io.github.verdux0.sendo.core.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Lee un QR de una foto (C5-05, «Unirse con QR»). Recibe los píxeles ARGB ya reducidos: la app
 * hace la foto con la cámara del sistema, sin pedir permiso de cámara ni añadir librerías.
 */
object QrReader {
    fun decode(width: Int, height: Int, argb: IntArray): String? {
        require(argb.size == width * height) { "Tamaño de imagen incoherente" }
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        return read(RGBLuminanceSource(width, height, argb), hints)
    }

    /**
     * Lee un QR de un fotograma de la cámara en vivo (1.4): solo el brillo (plano Y de YUV), con
     * [rowStride] bytes por fila. Rápido: sin «esforzarse más», porque llegan varios por segundo.
     */
    fun decodeLuminance(luma: ByteArray, rowStride: Int, width: Int, height: Int): String? {
        require(rowStride >= width && luma.size >= rowStride * (height - 1) + width) { "Fotograma incoherente" }
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        return read(PlanarYUVLuminanceSource(luma, rowStride, height, 0, 0, width, height, false), hints)
    }

    private fun read(source: LuminanceSource, hints: Map<DecodeHintType, Any>): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    } catch (_: NotFoundException) {
        null
    } catch (_: ReaderException) {
        null
    }
}
