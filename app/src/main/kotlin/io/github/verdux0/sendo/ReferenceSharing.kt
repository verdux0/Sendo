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

/** Lo que esta app comparte ahora por referencia: en qué servidor y cómo va. */
data class ActiveReferences(val token: String, val state: ReferenceState)

/**
 * Compartir por referencia desde la app de un visitante (v2). Los archivos no se suben: se anuncian
 * al servidor y se mandan solo cuando alguien los descarga. Se comparte en un solo servidor a la
 * vez; al salir de él (o con «Dejar de compartir») se despide y sus archivos pasan a gris.
 *
 * Lo compartido se apunta en el historial ([SharedHistory]) con su permiso de lectura permanente,
 * para poder «Volver a compartir» al entrar otra vez en ese servidor o en otro de la misma red.
 */
class ReferenceSharing(
    private val context: Context,
    private val scope: CoroutineScope,
    private val nick: () -> String,
    private val history: SharedHistory,
) {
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
            val net = withContext(Dispatchers.IO) { history.currentNetwork() } ?: "t:$token"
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
                        SharedHistory.Entry(net, token, room, newId(12), uri.toString(), file.name, host = false) to
                            file
                    }.getOrNull()
                }
            }
            if (refs.isEmpty()) return@launch
            history.update { it + refs.map { r -> r.first } }
            clientFor(base, token).share(refs.map { (e, file) -> SharedRef(e.fileId, e.room, file) })
        }
    }

    /**
     * Cuántos archivos se compartían en este servidor o en esta red y ahora no (para «Volver a
     * compartir»). Se llama fuera del hilo principal.
     */
    fun pendingFor(pageUrl: String): Int {
        val (_, token) = serverOf(pageUrl) ?: return 0
        if (_active.value?.token == token) return 0
        return mine(token, history.currentNetwork()).distinctBy { it.uri }.size
    }

    /**
     * Vuelve a compartir lo de antes en el servidor [pageUrl]. En el mismo servidor, con los mismos
     * ids y salas (así lo gris vuelve); en otro de la misma red, en su biblioteca principal. Los
     * que ya no existen se olvidan y se dicen en [onMissing].
     */
    fun reshare(pageUrl: String, onMissing: (List<String>) -> Unit = {}) {
        val (base, token) = serverOf(pageUrl) ?: return
        scope.launch {
            val (refs, missing) = withContext(Dispatchers.IO) {
                val net = history.currentNetwork()
                val stored = mine(token, net).distinctBy { it.uri }
                val (alive, gone) = stored.partition { history.readable(context.contentResolver, it.uri) }
                history.remove { e -> !e.host && gone.any { it.uri == e.uri } }
                // Desde ahora cuentan como compartidos en este servidor (y en esta red).
                val moved = alive.map { e ->
                    if (e.token == token) e else e.copy(token = token, room = "", net = net ?: e.net)
                }
                history.update { list -> list.filter { e -> e.host || alive.none { it.uri == e.uri } } + moved }
                val files = moved.mapNotNull { e ->
                    runCatching {
                        SharedRef(e.fileId, e.room, ContentUriFile.from(context.contentResolver, Uri.parse(e.uri)))
                    }.getOrNull()
                }
                files to gone.map { it.name.ifEmpty { Uri.parse(it.uri).lastPathSegment.orEmpty() } }
            }
            if (refs.isNotEmpty()) clientFor(base, token).share(refs)
            if (missing.isNotEmpty()) onMissing(missing)
        }
    }

    /** Deja de compartir: se despide del servidor (sus archivos pasan a gris para los demás). */
    fun stop() {
        job?.cancel()
        job = null
        client = null
        _active.value = null
    }

    /** No volver a ofrecer lo compartido en [pageUrl] ni en su red. Fuera del hilo principal. */
    fun forget(pageUrl: String) {
        val (_, token) = serverOf(pageUrl) ?: return
        val net = history.currentNetwork()
        history.remove { e -> !e.host && (e.token == token || (net != null && e.net == net)) }
    }

    private fun mine(token: String, net: String?) =
        history.load().filter { e -> !e.host && (e.token == token || (net != null && e.net == net)) }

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
        // Desde segundo plano Android 12+ puede negarse: sin aviso, pero sin tumbar la app.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, SharingService::class.java)) }
        return created
    }

    private suspend fun thumbnail(file: ServedFile): ByteArray? =
        thumbnails.of(LibraryItem("x" + System.identityHashCode(file), file, Owner.Host, 0))

    private fun newId(bytes: Int): String {
        val b = ByteArray(bytes)
        random.nextBytes(b)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }

    companion object {
        private const val KEY_ID = "id"

        /** `http://ip:puerto` y el token de una página de servidor (`…/s/{token}…`). */
        fun serverOf(pageUrl: String): Pair<String, String>? {
            val m = Regex("^(http://[0-9.]+:[0-9]+)/[sg]/([A-Za-z0-9_-]{4,128})").find(pageUrl) ?: return null
            return m.groupValues[1] to m.groupValues[2]
        }
    }
}
