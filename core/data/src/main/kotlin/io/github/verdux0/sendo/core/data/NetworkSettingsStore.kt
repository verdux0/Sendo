package io.github.verdux0.sendo.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Lo que el dueño escribió para su red propia, tal cual. Vacío significa «al azar». */
data class NetworkSettings(val name: String = "", val password: String = "")

/**
 * Guarda en el móvil el nombre y la contraseña de la red propia (N6-01). Solo se guardan en la
 * carpeta privada de la app; nunca salen del móvil salvo en el QR de red de cada sesión.
 */
class NetworkSettingsStore(context: Context) {
    private val store = context.applicationContext.settings

    val settings: Flow<NetworkSettings> = store.data.map {
        NetworkSettings(name = it[NAME].orEmpty(), password = it[PASSWORD].orEmpty())
    }

    suspend fun save(value: NetworkSettings) {
        store.edit {
            it[NAME] = value.name
            it[PASSWORD] = value.password
        }
    }

    /** Dirección del último servidor encontrado (v2): se pregunta primero la próxima vez. */
    val lastServerHost: Flow<String> = store.data.map { it[LAST_SERVER].orEmpty() }

    suspend fun saveLastServerHost(host: String) {
        store.edit { it[LAST_SERVER] = host }
    }

    private companion object {
        val LAST_SERVER = stringPreferencesKey("ultimo_servidor")
        val NAME = stringPreferencesKey("red_nombre")
        val PASSWORD = stringPreferencesKey("red_contrasena")
    }
}
