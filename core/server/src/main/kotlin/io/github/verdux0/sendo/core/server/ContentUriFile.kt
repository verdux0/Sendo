package io.github.verdux0.sendo.core.server

import android.annotation.TargetApi
import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Size
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Archivo elegido por el usuario, servido desde su `content://` sin copiarlo.
 * Usa `openAssetFileDescriptor` para poder saltar a una posición y responder rangos HTTP.
 */
class ContentUriFile(
    private val resolver: ContentResolver,
    val uri: Uri,
    override val name: String,
    override val size: Long?,
    override val mime: String,
) : ServedFile {

    /** Miniatura que ya tiene el sistema (fotos y vídeos, girada como toca), Android 10 o superior. */
    @TargetApi(Build.VERSION_CODES.Q)
    fun systemThumbnail(px: Int): Bitmap = resolver.loadThumbnail(uri, Size(px, px), null)

    /** Descriptor del archivo, para quien lo lee a saltos (la portada de un audio). Quien llama lo cierra. */
    fun openDescriptor(): ParcelFileDescriptor? = resolver.openFileDescriptor(uri, "r")

    override fun openAt(offset: Long): InputStream {
        val afd = resolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("No se puede abrir $uri")
        val stream = afd.createInputStream()
        if (offset > 0) {
            if (stream is FileInputStream) {
                stream.channel.position(stream.channel.position() + offset)
            } else {
                skipFully(stream, offset)
            }
        }
        return stream
    }

    private fun skipFully(stream: InputStream, count: Long) {
        var left = count
        while (left > 0) {
            val skipped = stream.skip(left)
            if (skipped <= 0) {
                if (stream.read() < 0) throw IOException("Fin del archivo antes de la posición pedida")
                left--
            } else {
                left -= skipped
            }
        }
    }

    companion object {
        /** Lee nombre, tamaño y tipo MIME del proveedor (tarea S6-01). */
        fun from(resolver: ContentResolver, uri: Uri): ContentUriFile {
            var name: String? = null
            var size: Long? = null
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val nameCol = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeCol = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nameCol >= 0 && !c.isNull(nameCol)) name = c.getString(nameCol)
                        if (sizeCol >= 0 && !c.isNull(sizeCol)) size = c.getLong(sizeCol)
                    }
                }
            return ContentUriFile(
                resolver = resolver,
                uri = uri,
                name = name ?: uri.lastPathSegment ?: "archivo",
                size = size,
                mime = resolver.getType(uri) ?: "application/octet-stream",
            )
        }
    }
}
