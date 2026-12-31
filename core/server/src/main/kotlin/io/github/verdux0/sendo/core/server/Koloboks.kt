package io.github.verdux0.sendo.core.server

/**
 * Los koloboks de Aiwan (kolobok.us) que lleva el APK, en `resources/web/kolobok/<colección>/`.
 * Permiso del autor y licencia en `web/kolobok/PERMISO.md`. Los GIF van sin modificar.
 */
internal object Koloboks {
    val SETS = setOf("big_standart", "big_he_and_she", "big_madhouse", "midi_standart")
    private val NAME = Regex("[a-z0-9_-]{1,40}\\.gif")
    private val cache = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** El GIF [name] de la colección [set]; null si no existe o el nombre no es de los suyos. */
    fun gif(set: String?, name: String?): ByteArray? {
        if (set !in SETS || name == null || !NAME.matches(name)) return null
        val path = "/web/kolobok/$set/$name"
        cache[path]?.let { return it }
        val bytes = Koloboks::class.java.getResourceAsStream(path)?.use { it.readBytes() } ?: return null
        return bytes.also { cache[path] = it }
    }
}
