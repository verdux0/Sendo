package io.github.verdux0.sendo

import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build

/**
 * Lo que hace falta para enlazar dos redes de Sendo (C5-07, puente de la 1.3). Solo consulta
 * capacidades del sistema: no enciende el Bluetooth ni pide permisos. null es «no se puede saber
 * en esta versión de Android».
 */
data class BridgeCaps(
    val ble: Boolean,
    /** Canales L2CAP sobre Bluetooth LE: la vía elegida para el puente (Android 10 o superior). */
    val l2cap: Boolean,
    /** Wi-Fi cliente y punto de acceso a la vez: el puente por Wi-Fi, si algún día compensa. */
    val staAp: Boolean?,
    val wifiAware: Boolean,
    /** Wi-Fi Direct (v2, fase 3: solo se informa). */
    val wifiDirect: Boolean = false,
) {
    val canBridge: Boolean get() = l2cap

    companion object {
        fun of(context: Context): BridgeCaps {
            val pm = context.packageManager
            val ble = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
            val staAp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { context.getSystemService(WifiManager::class.java)?.isStaApConcurrencySupported }
                    .getOrNull()
            } else {
                null
            }
            return BridgeCaps(
                ble = ble,
                l2cap = ble && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
                staAp = staAp,
                wifiAware = pm.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE),
                wifiDirect = pm.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT),
            )
        }
    }
}
