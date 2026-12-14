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
 * nombre real ni teléfono.
 *
 * Las versiones 1.x guardaban también la Wi-Fi del router («router_nombre», «router_contrasena»);
 * la v2 ya no la pide ni la usa, y no se lee. No se borra del disco sin decidirlo antes.
 */
data class Profile(
    val nick: String = "",
    /** Color del nickname, de la paleta del chat; vacío = el que le toque. */
    val color: String = "",
    /** Tamaño de letra de Ajustes, de 1 (normal) a 4 (muy grande); vale para la app y el chat. */
    val textSize: Int = 1,
    val serverName: String = "",
    val allowRooms: Boolean = true,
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
        val STATION = booleanPreferencesKey("servidor_estacion")
        val VISITORS = booleanPreferencesKey("servidor_visitantes")
    }
}
