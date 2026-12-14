package io.github.verdux0.sendo.core.network

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiSsid
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Modo A (tareas S2-02, S2-03, S2-04): la app crea un hotspot solo local. No comparte datos
 * móviles y no se puede encender desde la app si el hotspot normal ya está activo.
 *
 * Nombre y clave (N6-01): desde Android 17 se usan los que dé [preferred]; antes, o si el
 * sistema rechaza la configuración, Android los genera al azar como siempre.
 *
 * Requiere `NEARBY_WIFI_DEVICES` (Android 13+) o la ubicación precisa (8 a 12); la app los
 * pide antes de llamar a [acquire].
 */
class LocalOnlyHotspotSource(
    context: Context,
    private val candidates: () -> List<InterfaceAddress> = InterfaceResolver::systemCandidates,
    private val preferred: () -> HotspotCredentials? = { null },
) : NetworkSource {
    private val appContext = context.applicationContext
    private val wifi = appContext.getSystemService(WifiManager::class.java)

    override val mode: NetMode = NetMode.HOTSPOT_LOCAL

    @SuppressLint("MissingPermission")
    override suspend fun acquire(): LocalNetwork {
        val wanted = preferred().takeIf { customSupported }
        // Android puede apagar el hotspot solo local por su cuenta; la sesión lo sabrá por `lost`.
        val stopped = MutableStateFlow(false)
        val onStopped = { stopped.value = true }
        val reservation = if (wanted == null) {
            startReservation(null, onStopped)
        } else {
            try {
                startReservation(wanted, onStopped)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetError) {
                // El sistema no acepta la configuración: se sigue con una red aleatoria.
                startReservation(null, onStopped)
            }
        }
        try {
            val (ssid, pass) = credentials(reservation)
            val security = security(reservation)
            val ip = waitForHotspotIp() ?: throw NetError.Incompatible("El hotspot no tiene dirección IP")
            return LocalNetwork(
                mode = mode,
                ssid = ssid,
                passphrase = pass,
                ipv4 = ip,
                close = { reservation.close() },
                security = security,
                lost = stopped.filter { it }.map { },
            )
        } catch (e: Throwable) {
            reservation.close()
            throw e
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun startReservation(
        wanted: HotspotCredentials?,
        onStopped: () -> Unit,
    ): WifiManager.LocalOnlyHotspotReservation =
        suspendCancellableCoroutine { cont ->
            val callback = object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                    if (cont.isActive) cont.resume(reservation) else reservation.close()
                }

                override fun onStopped() {
                    // El sistema lo ha parado (sin clientes un rato, otra app, ahorro…): avisar a la sesión.
                    onStopped()
                }

                override fun onFailed(reason: Int) {
                    if (cont.isActive) cont.resumeWith(Result.failure(HotspotErrors.fromReason(reason)))
                }
            }
            try {
                if (wanted != null && Build.VERSION.SDK_INT >= HotspotCredentialRules.MIN_API) {
                    startWithConfiguration(wanted, callback)
                } else {
                    wifi.startLocalOnlyHotspot(callback, Handler(Looper.getMainLooper()))
                }
            } catch (e: IllegalArgumentException) {
                cont.resumeWith(Result.failure(NetError.Incompatible(e.message ?: "Configuración no válida")))
            } catch (e: SecurityException) {
                cont.resumeWith(Result.failure(NetError.Forbidden(e.message ?: "Falta un permiso")))
            } catch (e: IllegalStateException) {
                // Ya hay una petición en curso o el hotspot normal está encendido.
                cont.resumeWith(Result.failure(NetError.Incompatible(e.message ?: "Hotspot no disponible")))
            }
        }

    @SuppressLint("MissingPermission")
    @TargetApi(HotspotCredentialRules.MIN_API)
    private fun startWithConfiguration(wanted: HotspotCredentials, callback: WifiManager.LocalOnlyHotspotCallback) {
        val config = SoftApConfiguration.Builder()
            .setWifiSsid(WifiSsid.fromBytes(wanted.ssid.toByteArray(Charsets.UTF_8)))
            .setPassphrase(wanted.passphrase, securityType())
            .build()
        wifi.startLocalOnlyHotspotWithConfiguration(config, appContext.mainExecutor, callback)
    }

    /**
     * WPA3 en modo transición si el móvil lo soporta (C5-06): con WPA3 no se pueden probar
     * contraseñas sin conexión, y la transición deja entrar a los móviles que solo tienen WPA2.
     */
    private fun securityType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && wifi.isWpa3SaeSupported) {
        SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION
    } else {
        SoftApConfiguration.SECURITY_TYPE_WPA2_PSK
    }

    private fun security(reservation: WifiManager.LocalOnlyHotspotReservation): WifiSecurity? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return when (reservation.softApConfiguration.securityType) {
            SoftApConfiguration.SECURITY_TYPE_OPEN -> WifiSecurity.OPEN
            SoftApConfiguration.SECURITY_TYPE_WPA2_PSK -> WifiSecurity.WPA2
            SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION -> WifiSecurity.WPA3_TRANSITION
            SoftApConfiguration.SECURITY_TYPE_WPA3_SAE -> WifiSecurity.WPA3
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun credentials(reservation: WifiManager.LocalOnlyHotspotReservation): Pair<String, String?> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val config = reservation.softApConfiguration
            val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                config.wifiSsid?.toString()
            } else {
                config.ssid
            }
            HotspotText.cleanSsid(ssid) to config.passphrase
        } else {
            val config = reservation.wifiConfiguration
                ?: throw NetError.Incompatible("El sistema no da los datos del hotspot")
            HotspotText.cleanSsid(config.SSID) to config.preSharedKey?.let(HotspotText::cleanSsid)
        }

    /** La interfaz del hotspot tarda un poco en tener IP tras `onStarted`. */
    private suspend fun waitForHotspotIp(): Inet4Address? {
        repeat(IP_ATTEMPTS) {
            InterfaceResolver.pickHotspot(candidates())?.let { return it }
            delay(IP_RETRY_MILLIS)
        }
        // Algunos móviles montan el hotspot sobre la propia wlan0 al apagar la Wi-Fi cliente.
        return InterfaceResolver.pick(candidates(), InterfaceResolver.HOTSPOT_NAMES)
    }

    companion object {
        private const val IP_ATTEMPTS = 20
        private const val IP_RETRY_MILLIS = 250L

        /** Si este Android deja a la app elegir nombre y contraseña de la red. */
        val customSupported: Boolean get() = Build.VERSION.SDK_INT >= HotspotCredentialRules.MIN_API
    }
}

/** Traducción de los fallos del hotspot a errores con explicación. */
object HotspotErrors {
    fun fromReason(reason: Int): NetError = when (reason) {
        WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL -> NetError.NoChannel()

        WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE ->
            NetError.Incompatible("Apaga el punto de acceso normal e inténtalo de nuevo")

        WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED ->
            NetError.Forbidden("Este móvil no permite crear puntos de acceso")

        else -> NetError.Incompatible("El móvil no pudo crear la red (código $reason)")
    }
}
