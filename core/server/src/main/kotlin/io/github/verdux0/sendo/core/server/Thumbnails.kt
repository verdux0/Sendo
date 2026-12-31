package io.github.verdux0.sendo.core.server

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.util.Size
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Miniatura JPEG de un archivo; null si no es foto, vídeo ni audio con portada, o no se puede leer. */
fun interface Thumbnailer {
    fun jpeg(file: ServedFile): ByteArray?
}

/**
 * Miniaturas de la galería (v2, fase 2): unos pocos KB en vez de la foto entera. Se hacen al
 * pedirlas (la página las pide al verlas, `loading=lazy`), de dos en dos para no gastar memoria, y
 * se guardan en memoria las últimas [MAX_CACHED].
 */
class Thumbnails(private val make: Thumbnailer = AndroidThumbnailer) {
    private val gate = Semaphore(PARALLEL)
    private val cache = object : LinkedHashMap<String, ByteArray>(MAX_CACHED, LOAD, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>) = size > MAX_CACHED
    }

    /** La miniatura del archivo [item]; null si no tiene. */
    suspend fun of(item: LibraryItem): ByteArray? {
        synchronized(cache) { cache[item.id] }?.let { return it }
        val kind = MediaKind.of(item.file.name, item.file.mime)
        if (kind != MediaKind.PHOTO && kind != MediaKind.VIDEO && kind != MediaKind.AUDIO) return null
        val bytes = gate.withPermit {
            withContext(Dispatchers.IO) { runCatching { make.jpeg(item.file) }.getOrNull() }
        } ?: return null
        synchronized(cache) { cache[item.id] = bytes }
        return bytes
    }

    private companion object {
        const val PARALLEL = 2
        const val MAX_CACHED = 300
        const val LOAD = 0.75f
    }
}

/** Con lo que trae Android: la miniatura del sistema si la hay; si no, la foto reducida al leerla. */
object AndroidThumbnailer : Thumbnailer {
    /** Lado de la miniatura en píxeles: nítida en una tarjeta de unos 170 dp a 2x. */
    private const val PX = 360
    private const val QUALITY = 78

    override fun jpeg(file: ServedFile): ByteArray? {
        val kind = MediaKind.of(file.name, file.mime)
        val video = kind == MediaKind.VIDEO
        val bitmap = when {
            // v2: la portada que trae la canción (ID3, MP4…), para la tarjeta de música.
            kind == MediaKind.AUDIO -> audioCover(file)

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && file is ContentUriFile -> file.systemThumbnail(PX)

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && file is UploadedFile && video ->
                ThumbnailUtils.createVideoThumbnail(file.file, Size(PX, PX), null)

            video -> null

            else -> decodeSmall(file)
        } ?: return null
        return try {
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
                out.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** La portada incrustada en un audio, reducida; null si no tiene o no se puede leer. */
    private fun audioCover(file: ServedFile): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            when (file) {
                is UploadedFile -> retriever.setDataSource(file.file.path)

                // Se puede cerrar en cuanto vuelve setDataSource (lo dice la documentación).
                is ContentUriFile ->
                    file.openDescriptor()?.use { retriever.setDataSource(it.fileDescriptor) } ?: return null

                else -> return null
            }
            val picture = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(picture, 0, picture.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PX) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(picture, 0, picture.size, options)
        } catch (_: RuntimeException) {
            return null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Lee la foto ya reducida (inSampleSize) y la gira según su EXIF, que BitmapFactory ignora. */
    private fun decodeSmall(file: ServedFile): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        file.openAt(0).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PX) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = file.openAt(0).use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val degrees = runCatching {
            when (file.openAt(0).use { ExifInterface(it) }.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
        if (degrees == 0) return decoded
        val turned = Bitmap.createBitmap(
            decoded,
            0,
            0,
            decoded.width,
            decoded.height,
            Matrix().apply { postRotate(degrees.toFloat()) },
            true,
        )
        if (turned !== decoded) decoded.recycle()
        return turned
    }
}
