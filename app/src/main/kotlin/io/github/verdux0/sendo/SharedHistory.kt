package io.github.verdux0.sendo

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import io.github.verdux0.sendo.core.network.NetworkFingerprint
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import org.json.JSONArray
import org.json.JSONObject

/**
 * Historial de lo compartido (v2, fase 4). Al salir de una red se guarda el permiso de lectura
 * permanente de cada archivo (no una copia, así que no ocupa) y, al volver a esa red, se ofrece
 * compartirlos otra vez. La red se reconoce por su huella ([NetworkFingerprint]); sin huella se
 * usa el token del servidor, como antes.
 *
 * Guarda lo del visitante (por referencia) y lo del anfitrión (su biblioteca) por separado.
 */
class SharedHistory(private val context: Context) {
    data class Entry(
        val net: String,
        val token: String,
        val room: String,
        val fileId: String,
        val uri: String,
        val name: String,
        val host: Boolean,
    )

    private val store = File(context.filesDir, "referencias.json")

    /** La huella de la Wi-Fi a la que está conectado el móvil ahora; null si no hay Wi-Fi. */
    fun currentNetwork(): String? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null

        @Suppress("DEPRECATION")
        val wifi = (listOfNotNull(cm.activeNetwork) + cm.allNetworks).firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: return null
        val link = cm.getLinkProperties(wifi) ?: return null
        val defaults = link.routes.filter { it.isDefaultRoute }
        val gateway = defaults.mapNotNull { it.gateway as? Inet4Address }.firstOrNull()?.hostAddress
        val routerV6 = defaults.mapNotNull { it.gateway as? Inet6Address }.firstOrNull()?.hostAddress
        val prefix = link.linkAddresses.firstOrNull { it.address is Inet4Address }?.prefixLength
        NetworkFingerprint.of(WifiSignal.details(context)?.ssid, gateway, prefix, routerV6)
    }.getOrNull()

    @Synchronized
    fun load(): List<Entry> = runCatching {
        val array = JSONArray(store.readText())
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val token = o.getString("t")
            Entry(
                net = o.optString("n").ifEmpty { "t:$token" },
                token = token,
                room = o.getString("r"),
                fileId = o.getString("f"),
                uri = o.getString("u"),
                name = o.optString("m"),
                host = o.optBoolean("h"),
            )
        }
    }.getOrDefault(emptyList())

    /** Cambia la lista leyendo y guardando bajo el mismo cerrojo: dos cambios a la vez no se pisan. */
    @Synchronized
    fun update(change: (List<Entry>) -> List<Entry>) = save(change(load()))

    /** Guarda [list]; solo las últimas [MAX_NETWORKS] redes. Devuelve los permisos de las que salen. */
    @Synchronized
    fun save(list: List<Entry>) {
        val nets = list.map { it.net }.distinct().takeLast(MAX_NETWORKS).toSet()
        val (kept, gone) = list.partition { it.net in nets }
        val array = JSONArray()
        kept.forEach { e ->
            array.put(
                JSONObject().put("n", e.net).put("t", e.token).put("r", e.room).put("f", e.fileId)
                    .put("u", e.uri).put("m", e.name).put("h", e.host),
            )
        }
        runCatching { store.writeText(array.toString()) }
        release(gone.map { it.uri }, kept)
    }

    /** Quita las entradas que cumplan [drop] y devuelve sus permisos si nadie más los usa. */
    @Synchronized
    fun remove(drop: (Entry) -> Boolean) {
        val (gone, kept) = load().partition(drop)
        if (gone.isEmpty()) return
        save(kept)
        release(gone.map { it.uri }, kept)
    }

    /** Las direcciones con permiso que hay que conservar (no se devuelven al abrir la app). */
    fun keptUris(): Set<Uri> = load().map { Uri.parse(it.uri) }.toSet()

    /** Si [uri] sigue existiendo y se puede leer. */
    fun readable(resolver: ContentResolver, uri: String): Boolean =
        runCatching { resolver.openInputStream(Uri.parse(uri))?.use { true } ?: false }.getOrDefault(false)

    private fun release(uris: List<String>, kept: List<Entry>) {
        val still = kept.map { it.uri }.toSet()
        uris.filter { it !in still }.distinct().forEach { uri ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
    }

    private companion object {
        const val MAX_NETWORKS = 10
    }
}
