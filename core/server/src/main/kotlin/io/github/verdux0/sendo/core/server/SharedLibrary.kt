package io.github.verdux0.sendo.core.server

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Quién ha puesto un archivo en la biblioteca (B4-06). */
sealed interface Owner {
    /** El dueño del móvil que comparte. */
    data object Host : Owner

    /**
     * Un visitante que lo subió desde la página, con su nickname. [passId]: su pase del chat, si
     * se supo (v2): así sus archivos siguen siendo suyos aunque cambie de nickname.
     */
    data class Visitor(val nickname: String, val passId: String? = null) : Owner
}

/**
 * Un archivo de la biblioteca. [autoName]: su nombre lo puso el sistema o una app (v2); se calcula
 * una vez al añadirlo y la galería lo recorta con «…» en vez de enseñarlo entero.
 *
 * [label]: nombre corto y legible que no cambia (`foto-3`, `doc-1`…), para citarlo en el chat
 * aunque el archivo se llame `IMG_20240612_093512.jpg`. Lo identifica [id]; la etiqueta solo es
 * única dentro de su biblioteca.
 */
data class LibraryItem(
    val id: String,
    val file: ServedFile,
    val owner: Owner,
    val addedAtMillis: Long,
    val autoName: Boolean = FileNames.isAutomatic(file.name),
    val label: String = "",
)

/**
 * Límites de las subidas de visitantes (B4-05). Se guardan en [dir], dentro de la carpeta
 * privada de la app, y se borran al terminar la sesión.
 */
data class UploadPolicy(
    val dir: File,
    val maxFileBytes: Long = 2L * GIB,
    val maxTotalBytes: Long = 8L * GIB,
    val minFreeBytes: Long = 512L * MIB,
) {
    companion object {
        const val MIB = 1024L * 1024
        const val GIB = 1024L * MIB
    }
}

/**
 * Biblioteca de una sesión (B4-01): la llenan el dueño desde la app y, si lo permite, los
 * visitantes desde la página. Los archivos del dueño no se copian; las subidas sí, en [UploadPolicy.dir].
 */
class SharedLibrary(
    val uploadPolicy: UploadPolicy? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    private val _items = MutableStateFlow<List<LibraryItem>>(emptyList())
    val items: StateFlow<List<LibraryItem>> = _items.asStateFlow()

    private val _uploadsAllowed = MutableStateFlow(false)
    val uploadsAllowed: StateFlow<Boolean> = _uploadsAllowed.asStateFlow()

    /** Apagado por defecto; solo se puede encender si hay carpeta para las subidas. */
    fun setUploadsAllowed(allowed: Boolean) {
        _uploadsAllowed.value = allowed && uploadPolicy != null
    }

    /** Cuántos de cada tipo se han añadido: la etiqueta nunca se repite aunque se quite alguno. */
    private val counters = HashMap<String, Int>()

    fun add(file: ServedFile, owner: Owner = Owner.Host): LibraryItem {
        val word = labelWord(MediaKind.of(file.name, file.mime))
        val n = synchronized(counters) { (counters[word] ?: 0).plus(1).also { counters[word] = it } }
        val item = LibraryItem(newId(), file, owner, clock(), label = "$word-$n")
        _items.update { it + item }
        return item
    }

    fun find(id: String?): LibraryItem? = id?.let { wanted -> _items.value.firstOrNull { it.id == wanted } }

    /** Quita un archivo; si era una subida, borra también su copia. */
    fun remove(id: String): Boolean {
        var removed: LibraryItem? = null
        _items.update { list ->
            removed = list.firstOrNull { it.id == id }
            list.filterNot { it.id == id }
        }
        (removed?.file as? UploadedFile)?.file?.delete()
        return removed != null
    }

    /** Bytes ocupados por las subidas de esta sesión. */
    fun uploadedBytes(): Long = _items.value.sumOf { (it.file as? UploadedFile)?.file?.length() ?: 0L }

    /** Vacía la biblioteca y borra las subidas de los visitantes. */
    fun clear() {
        _items.value = emptyList()
        synchronized(counters) { counters.clear() }
        _uploadsAllowed.value = false
        uploadPolicy?.dir?.listFiles()?.forEach { it.delete() }
    }

    private fun newId(): String {
        val bytes = ByteArray(ID_BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        private const val ID_BYTES = 9

        /** La palabra de la etiqueta según el tipo: corta y fácil de teclear. */
        fun labelWord(kind: MediaKind): String = when (kind) {
            MediaKind.PHOTO -> "foto"
            MediaKind.VIDEO -> "video"
            MediaKind.AUDIO -> "audio"
            MediaKind.DOCUMENT -> "doc"
            MediaKind.OTHER -> "archivo"
        }
    }
}
