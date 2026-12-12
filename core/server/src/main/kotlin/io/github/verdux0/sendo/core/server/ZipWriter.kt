package io.github.verdux0.sendo.core.server

import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * «Descargar todo» (B4-04): un ZIP escrito al vuelo, sin comprimir (las fotos y los vídeos
 * ya vienen comprimidos) y sin archivos temporales. Admite ZIP64 para más de 4 GB.
 */
object ZipWriter {
    fun write(items: List<LibraryItem>, out: OutputStream) {
        val zip = ZipOutputStream(out)
        zip.setLevel(Deflater.NO_COMPRESSION)
        val used = HashSet<String>()
        for (item in items) {
            zip.putNextEntry(ZipEntry(entryName(item.file.name, used)))
            item.file.openAt(0).use { it.copyTo(zip, BUFFER) }
            zip.closeEntry()
        }
        zip.finish()
        zip.flush()
    }

    /** Dentro del ZIP no puede haber dos entradas con el mismo nombre. */
    fun entryName(name: String, used: MutableSet<String>): String {
        val clean = Uploads.sanitizeFileName(name) ?: "archivo"
        if (used.add(clean.lowercase())) return clean
        val dot = clean.lastIndexOf('.')
        val stem = if (dot > 0) clean.substring(0, dot) else clean
        val ext = if (dot > 0) clean.substring(dot) else ""
        var n = 2
        while (true) {
            val candidate = "$stem ($n)$ext"
            if (used.add(candidate.lowercase())) return candidate
            n++
        }
    }

    private const val BUFFER = 64 * 1024
}
