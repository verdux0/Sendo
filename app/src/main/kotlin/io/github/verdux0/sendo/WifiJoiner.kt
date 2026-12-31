package io.github.verdux0.sendo

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.verdux0.sendo.core.qr.JoinTarget
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Conectarse a la Wi-Fi de un QR sin pasar por los ajustes (v2, fase 1). Android 10 o superior:
 * `WifiNetworkSpecifier` pide la red solo para Sendo (el sistema enseña su propio aviso) y la app
 * la usa para todo, también la página del chat. Antes de Android 10 no hay forma permitida: se
 * abren los ajustes de Wi-Fi, como en la 1.5.
 */
class WifiJoiner(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** Pide la red y espera a tenerla; null si el usuario la rechaza o no aparece a tiempo. */
    suspend fun join(wifi: JoinTarget.Wifi): Network? {
        if (!supported) return null
        leave()
        return request(wifi)
    }

    /** Suelta la red pedida: la app vuelve a usar la Wi-Fi normal del móvil. */
    fun leave() {
        val current = callback ?: return
        callback = null
        runCatching { connectivity.bindProcessToNetwork(null) }
        runCatching { connectivity.unregisterNetworkCallback(current) }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun request(wifi: JoinTarget.Wifi): Network? = suspendCancellableCoroutine { cont ->
        val spec = WifiNetworkSpecifier.Builder().setSsid(wifi.ssid).apply {
            val pass = wifi.password
            when {
                pass.isNullOrEmpty() -> Unit
                wifi.security == JoinTarget.WifiSecurity.WPA3 -> setWpa3Passphrase(pass)
                else -> setWpa2Passphrase(pass)
            }
        }.build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                connectivity.bindProcessToNetwork(network)
                if (cont.isActive) cont.resume(network)
            }

            override fun onUnavailable() {
                if (callback === this) callback = null
                if (cont.isActive) cont.resume(null)
            }
        }
        callback = cb
        runCatching { connectivity.requestNetwork(request, cb, TIMEOUT_MILLIS) }
            .onFailure { if (cont.isActive) cont.resume(null) }
        cont.invokeOnCancellation { leave() }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 30_000
    }
}
