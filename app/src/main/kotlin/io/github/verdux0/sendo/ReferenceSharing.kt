package io.github.verdux0.sendo

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import io.github.verdux0.sendo.core.server.ContentUriFile
import io.github.verdux0.sendo.core.server.LibraryItem
import io.github.verdux0.sendo.core.server.Owner
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.server.Thumbnails
import io.github.verdux0.sendo.core.session.ReferenceClient
import io.github.verdux0.sendo.core.session.ReferenceState
import io.github.verdux0.sendo.core.session.SharedRef
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Lo que esta app comparte ahora por referencia: en qué servidor y cómo va. */
data class ActiveReferences(val token: String, val state: ReferenceState)

/**
 * Compartir por referencia desde la app de un visitante (v2). Los archivos no se suben: se anuncian
 * al servidor y se mandan solo cuando alguien los descarga. Se comparte en un solo servidor a la
 * vez; al salir de él (o con «Dejar de compartir») se despide y sus archivos pasan a gris.
 *
 * Lo compartido se apunta en `referencias.json` con su permiso de lectura permanente, para poder
 * «Volver a compartir» al entrar otra vez en el mismo servidor mientras siga activo.
 */
class ReferenceSharing(
    private val context: Context,
    private val scope: CoroutineScope,
    private val nick: () -> String,
) {
    private val store = File(context.filesDir, "referencias.json")
    private val random = SecureRandom()
    private val thumbnails = Thumbnails()
    private val _active = MutableStateFlow<ActiveReferences?>(null)
    val active: StateFlow<ActiveReferences?> = _active.asStateFlow()

    private var client: ReferenceClient? = null
    private var job: Job? = null

    /** Id de esta app ante los servidores; no cambia, para recuperar lo compartido al volver. */
    private val ownerId: String by lazy {
        val prefs = context.getSharedPreferences("referencias", Context.MODE_PRIVATE)
        prefs.getString(KEY_ID, null) ?: newId(16).also { prefs.edit().putString(KEY_ID, it).apply() }
    }

    /** Comparte [uris] en la sala [room] del servidor de la página [pageUrl] (`http://ip:puerto/s/{token}`). */
    fun share(pageUrl: String, room: String, uris: List<Uri>) {
        val (base, token) = serverOf(pageUrl) ?: return
        scope.launch {
            val refs = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching {
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION,
                            )
                        }
                        val file = ContentUriFile.from(context.contentResolver, uri).also { it.openAt(0).close() }
                        Stored(token, room, newId(12), uri.toString()) to file
                    }.getOrNull()
                }
            }
            if (refs.isEmpty()) return@launch
            save(load() + refs.map { it.first })
            clientFor(base, token).share(refs.map { (s, file) -> SharedRef(s.fileId, s.room, file) })
        }
    }

    /** Cuántos archivos se compartían en el servidor [pageUrl] y ahora no (para «Volver a compartir»). */
    fun pendingFor(pageUrl: String): Int {
        val (_, token) = serverOf(pageUrl) ?: return 0
        if (_active.value?.token == token) return 0
        return load().count { it.token == token }
    }

    /** Vuelve a compartir lo de antes en el servidor [pageUrl]: mismos ids, así lo gris vuelve. */
    fun reshare(pageUrl: String) {
        val (base, token) = serverOf(pageUrl) ?: return
        scope.launch {
            val stored = load().filter { it.token == token }
            val refs = withContext(Dispatchers.IO) {
                stored.mapNotNull { s ->
                    runCatching {
                        SharedRef(s.fileId, s.room, ContentUriFile.from(context.contentResolver, Uri.parse(s.uri)))
                    }.getOrNull()
                }
            }
            if (refs.isNotEmpty()) clientFor(base, token).share(refs)
        }
    }

    /** Deja de compartir: se despide del servidor (sus archivos pasan a gris para los demás). */
    fun stop() {
        job?.cancel()
        job = null
        client = null
        _active.value = null
    }

    /** No volver a ofrecer lo compartido en [pageUrl]. */
    fun forget(pageUrl: String) {
        val (_, token) = serverOf(pageUrl) ?: return
        val (gone, kept) = load().partition { it.token == token }
        save(kept)
        releaseUnused(gone, kept)
    }

    /** Las direcciones con permiso que hay que conservar (no se devuelven al abrir la app). */
    fun keptUris(): Set<Uri> = load().map { Uri.parse(it.uri) }.toSet()

    private fun clientFor(base: String, token: String): ReferenceClient {
        client?.takeIf { it.base == base && it.token == token }?.let { return it }
        stop()
        val created = ReferenceClient(base, token, ownerId, nick, ::thumbnail)
        client = created
        _active.value = ActiveReferences(token, created.state.value)
        job = scope.launch {
            launch { created.state.collect { s -> _active.value = ActiveReferences(token, s) } }
            created.run()
        }
        ContextCompat.startForegroundService(context, Intent(context, SharingService::class.java))
        return created
    }

    private suspend fun thumbnail(file: ServedFile): ByteArray? =
        thumbnails.of(LibraryItem("x" + System.identityHashCode(file), file, Owner.Host, 0))

    private data class Stored(val token: String, val room: String, val fileId: String, val uri: String)

    @Synchronized
    private fun load(): List<Stored> = runCatching {
        val array = JSONArray(store.readText())
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Stored(o.getString("t"), o.getString("r"), o.getString("f"), o.getString("u"))
        }
    }.getOrDefault(emptyList())

    /** Guarda lo compartido; solo los últimos [MAX_SERVERS] servidores, que los demás ya no existen. */
    @Synchronized
    private fun save(list: List<Stored>) {
        val tokens = list.map { it.token }.distinct().takeLast(MAX_SERVERS).toSet()
        val (kept, gone) = list.partition { it.token in tokens }
        val array = JSONArray()
        kept.forEach { s ->
            array.put(JSONObject().put("t", s.token).put("r", s.room).put("f", s.fileId).put("u", s.uri))
        }
        runCatching { store.writeText(array.toString()) }
        releaseUnused(gone, kept)
    }

    private fun releaseUnused(gone: List<Stored>, kept: List<Stored>) {
        val still = kept.map { it.uri }.toSet()
        gone.map { it.uri }.filter { it !in still }.distinct().forEach { uri ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
    }

    private fun newId(bytes: Int): String {
        val b = ByteArray(bytes)
        random.nextBytes(b)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }

    companion object {
        private const val KEY_ID = "id"
        private const val MAX_SERVERS = 10

        /** `http://ip:puerto` y el token de una página de servidor (`…/s/{token}…`). */
        fun serverOf(pageUrl: String): Pair<String, String>? {
            val m = Regex("^(http://[0-9.]+:[0-9]+)/[sg]/([A-Za-z0-9_-]{4,128})").find(pageUrl) ?: return null
            return m.groupValues[1] to m.groupValues[2]
        }
    }
}
