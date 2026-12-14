package io.github.verdux0.sendo.core.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * El pase y lo que el dueño decide de su servidor (C5-01, C5-12, C5-15). Solo un nickname: ni
 * nombre real ni teléfono. La Wi-Fi del router solo se usa para pintar su QR.
 */
data class Profile(
    val nick: String = "",
    /** Color del nickname, de la paleta del chat; vacío = el que le toque. */
    val color: String = "",
    /** Tamaño de letra de Ajustes, de 1 (normal) a 4 (muy grande); vale para la app y el chat. */
    val textSize: Int = 1,
    val serverName: String = "",
    val allowRooms: Boolean = true,
    val routerSsid: String = "",
    val routerPassword: String = "",
    /** Modo estación (R7-09): móvil fijo junto al router, no se apaga por inactividad. */
    val station: Boolean = false,
    /** Que los de otros servidores cercanos puedan visitar este (v2, fase 5a). */
    val allowVisitors: Boolean = false,
)

/** Escala de letra de cada tamaño de Ajustes; la misma que usa la web del chat. */
const val TEXT_SIZES = 4

fun textScale(size: Int): Float = when (size.coerceIn(1, TEXT_SIZES)) {
    2 -> 1.15f
    3 -> 1.3f
    4 -> 1.5f
    else -> 1f
}

class ProfileStore(context: Context) {
    private val store = context.applicationContext.settings

    val profile: Flow<Profile> = store.data.map {
        Profile(
            nick = it[NICK].orEmpty(),
            color = it[COLOR].orEmpty(),
            textSize = (it[TEXT_SIZE] ?: 1).coerceIn(1, TEXT_SIZES),
            serverName = it[SERVER].orEmpty(),
            allowRooms = it[ALLOW_ROOMS] ?: true,
            routerSsid = it[ROUTER_SSID].orEmpty(),
            routerPassword = it[ROUTER_PASS].orEmpty(),
            station = it[STATION] ?: false,
            allowVisitors = it[VISITORS] ?: false,
        )
    }

    suspend fun save(value: Profile) {
        store.edit {
            it[NICK] = value.nick
            it[COLOR] = value.color
            it[TEXT_SIZE] = value.textSize.coerceIn(1, TEXT_SIZES)
            it[SERVER] = value.serverName
            it[ALLOW_ROOMS] = value.allowRooms
            it[ROUTER_SSID] = value.routerSsid
            it[ROUTER_PASS] = value.routerPassword
            it[STATION] = value.station
            it[VISITORS] = value.allowVisitors
        }
    }

    private companion object {
        val NICK = stringPreferencesKey("pase_nick")
        val COLOR = stringPreferencesKey("pase_color")
        val TEXT_SIZE = intPreferencesKey("ajustes_texto")
        val SERVER = stringPreferencesKey("servidor_nombre")
        val ALLOW_ROOMS = booleanPreferencesKey("servidor_salas_abiertas")
        val ROUTER_SSID = stringPreferencesKey("router_nombre")
        val ROUTER_PASS = stringPreferencesKey("router_contrasena")
        val STATION = booleanPreferencesKey("servidor_estacion")
        val VISITORS = booleanPreferencesKey("servidor_visitantes")
    }
}
