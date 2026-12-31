package io.github.verdux0.sendo

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.verdux0.sendo.core.network.InterfaceResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Cómo llega la Wi-Fi a este móvil (C5-17). [level] va de 0 (nada) a 4 (excelente). */
data class SignalInfo(val rssi: Int, val level: Int)

/**
 * Lo demás de la Wi-Fi para el diagnóstico (v2, fase 3). Cada dato es null si no se sabe: el nombre
 * de la red, por ejemplo, Android solo lo da con el permiso de ubicación.
 */
data class WifiDetails(val ssid: String?, val ip: String?, val linkMbps: Int?, val bandGhz: String?)

/** Una antena de la misma red que se oye mejor que la actual. */
data class BetterAntenna(val rssi: Int, val current: Int)

/**
 * Señal de la Wi-Fi y «hay una antena mejor» (C5-17). La señal no necesita permisos; buscar otras
 * antenas sí (Android exige la ubicación para leer el escaneo), así que solo se hace si el usuario
 * lo pide y lo concede.
 */
object WifiSignal {
    /** Señal de la Wi-Fi a la que está conectado este móvil; null si no hay Wi-Fi. */
    fun current(context: Context): SignalInfo? {
        val info = wifiInfo(context) ?: return null
        val rssi = info.rssi
        if (rssi <= MIN_RSSI) return null
        return SignalInfo(rssi, level(context, rssi))
    }

    /** Nombre, IP, velocidad del enlace y banda de la Wi-Fi; null si no hay Wi-Fi. */
    fun details(context: Context): WifiDetails? {
        val info = wifiInfo(context) ?: return null

        @Suppress("DEPRECATION")
        val ssid = info.ssid?.trim('"')?.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID }
        val ip = runCatching {
            InterfaceResolver.pick(
                InterfaceResolver.systemCandidates().filter { it.name in InterfaceResolver.WIFI_NAMES },
                InterfaceResolver.WIFI_NAMES,
            )?.hostAddress
        }.getOrNull()
        val band = when (info.frequency) {
            in 2_400..2_500 -> "2,4"
            in 4_900..5_900 -> "5"
            in 5_925..7_125 -> "6"
            else -> null
        }
        return WifiDetails(ssid, ip, info.linkSpeed.takeIf { it > 0 }, band)
    }

    fun locationPermissions(): Array<String> =
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun canScan(context: Context): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED

    /**
     * Busca otra antena de la misma red con al menos [MARGIN_DB] dB más que la actual. Devuelve
     * null si no la hay o si no se puede saber.
     */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    suspend fun betterAntenna(context: Context): BetterAntenna? = withContext(Dispatchers.IO) {
        if (!canScan(context)) return@withContext null
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return@withContext null
        val info = wifiInfo(context) ?: return@withContext null
        val ssid =
            info.ssid?.trim('"')?.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID }
                ?: return@withContext null
        runCatching { wifi.startScan() }
        delay(SCAN_WAIT_MILLIS)
        val best = runCatching { wifi.scanResults }.getOrNull().orEmpty()
            .filter { it.SSID == ssid && !it.BSSID.equals(info.bssid, ignoreCase = true) }
            .maxByOrNull { it.level } ?: return@withContext null
        if (best.level >= info.rssi + MARGIN_DB) BetterAntenna(best.level, info.rssi) else null
    }

    @Suppress("DEPRECATION")
    private fun wifiInfo(context: Context): WifiInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null

            // La Wi-Fi aunque no sea la red principal (la de un móvil no tiene internet y Android
            // puede usar los datos para lo demás).
            @Suppress("DEPRECATION")
            val networks =
                listOfNotNull(cm.activeNetwork) + runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList())
            return networks.firstNotNullOfOrNull { n ->
                runCatching { cm.getNetworkCapabilities(n) }.getOrNull()
                    ?.takeIf { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
                    ?.transportInfo as? WifiInfo
            }
        }
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        return runCatching { wifi.connectionInfo }.getOrNull()?.takeIf { it.networkId != -1 }
    }

    @Suppress("DEPRECATION")
    private fun level(context: Context, rssi: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
            if (wifi != null) {
                val max = wifi.maxSignalLevel.coerceAtLeast(1)
                return wifi.calculateSignalLevel(rssi) * LEVELS / max
            }
        }
        return WifiManager.calculateSignalLevel(rssi, LEVELS + 1)
    }

    private const val LEVELS = 4
    private const val MIN_RSSI = -127
    private const val MARGIN_DB = 8
    private const val SCAN_WAIT_MILLIS = 3_000L
}
