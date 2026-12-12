package io.github.verdux0.sendo.core.data

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore

/** Un único archivo de ajustes en la carpeta privada de la app; nunca sale del móvil. */
internal val Context.settings by preferencesDataStore(name = "ajustes")
