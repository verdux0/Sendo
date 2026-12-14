package io.github.verdux0.sendo

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import io.github.verdux0.sendo.core.server.ContentUriFile

/**
 * El único dueño de los permisos de lectura de los archivos elegidos (v2). Los archivos no se
 * copian: se sirven desde su `content://`, así que el permiso tiene que durar mientras alguien los
 * use. Los usan la sesión del dueño (su biblioteca) y el historial (lo compartido antes, como
 * anfitrión o por referencia); [inUse] lo dice mirando esas dos fuentes, y un permiso solo se
 * devuelve si ninguna lo necesita. Así quitar un archivo no deja sin permiso al historial, ni el
 * historial a la sesión.
 */
class FileAccess(
    private val resolver: ContentResolver,
    /** Los archivos que la sesión o el historial usan ahora. */
    private val inUse: () -> Set<Uri>,
) {
    /**
     * Abre lo elegido con el selector: pide el permiso permanente (lo que llega por «Compartir» no
     * lo admite y se ignora), lee nombre, tamaño y tipo, y comprueba que se puede leer. Lo ilegible
     * no se devuelve. Fuera del hilo principal.
     */
    fun open(uris: List<Uri>): List<ContentUriFile> = uris.mapNotNull { uri ->
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        runCatching { ContentUriFile.from(resolver, uri).also { it.openAt(0).close() } }.getOrNull()
    }

    /** Los archivos con permiso permanente (sobrevive a la app): solo esos se pueden guardar en el historial. */
    fun kept(): Set<Uri> = resolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()

    /** Devuelve el permiso de los de [uris] que ya nadie usa. */
    fun releaseUnused(uris: Collection<Uri>) {
        if (uris.isEmpty()) return
        val used = inUse()
        uris.filter { it !in used }.distinct().forEach { uri ->
            runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }

    /** Devuelve todos los permisos permanentes que ya nadie usa (al abrir la app y al parar el servidor). */
    fun releaseAllUnused() = releaseUnused(resolver.persistedUriPermissions.map { it.uri })
}
