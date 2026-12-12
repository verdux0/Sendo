package io.github.verdux0.sendo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/** Permisos que pide el sistema para crear el hotspot solo local (modo A) y avisar del envío. */
object HotspotPermissions {
    fun hotspot(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    /** Lo que falta pedir para [mode]. La notificación es opcional: el envío sigue sin ella. */
    fun missing(context: Context, mode: SendMode): Array<String> {
        val wanted = buildList {
            if (mode == SendMode.OWN_NETWORK) addAll(hotspot())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return wanted.filterNot { granted(context, it) }.toTypedArray()
    }

    fun hotspotGranted(context: Context): Boolean = hotspot().all { granted(context, it) }

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** De Android 8 a 12 el hotspot falla con la ubicación apagada. */
    fun locationReady(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return true
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        return LocationManagerCompat.isLocationEnabled(manager)
    }
}

/** Permisos del puente por Bluetooth LE (C5-09). No se usan para saber la ubicación. */
object BridgePermissions {
    fun wanted(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
        )

        // Android 10 y 11: el escaneo BLE exige la ubicación (y tenerla encendida).
        else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun missing(context: Context): Array<String> = wanted().filterNot {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }.toTypedArray()
}
