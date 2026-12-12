package io.github.verdux0.sendo

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import io.github.verdux0.sendo.core.qr.QrReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * «Unirse con QR» (C5-05) sin pedir permiso de cámara: la foto la hace la cámara del sistema (o se
 * elige una captura) y aquí se busca el QR. La foto se reduce antes de leerla para no gastar memoria.
 */
object QrPhoto {
    private val SIDES = listOf(1600, 900)

    suspend fun read(resolver: ContentResolver, uri: Uri): String? = withContext(Dispatchers.Default) {
        SIDES.firstNotNullOfOrNull { side -> runCatching { decode(resolver, uri, side) }.getOrNull() }
    }

    private fun decode(resolver: ContentResolver, uri: Uri, maxSide: Int): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / (sample * 2) >= maxSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded =
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val bitmap = if (maxOf(decoded.width, decoded.height) > maxSide) {
            val scale = maxSide.toFloat() / maxOf(decoded.width, decoded.height)
            Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt(), (decoded.height * scale).toInt(), true)
                .also { if (it !== decoded) decoded.recycle() }
        } else {
            decoded
        }
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val result = QrReader.decode(bitmap.width, bitmap.height, pixels)
        bitmap.recycle()
        return result
    }
}
