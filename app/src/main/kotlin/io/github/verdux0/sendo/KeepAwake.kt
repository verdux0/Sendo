package io.github.verdux0.sendo

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

/**
 * Mantiene despiertos la CPU y la Wi-Fi mientras el móvil hace de servidor.
 *
 * Sin esto, con la pantalla apagada la CPU puede dormirse entre paquete y paquete: el proceso
 * sigue vivo gracias al servicio en primer plano, pero los temporizadores (pings del WebSocket,
 * anuncio en la red) se retrasan y la Wi-Fi entra en ahorro, así que los demás ven el servidor
 * lento o caído. Un servicio en primer plano conserva su bloqueo parcial incluso en Doze.
 *
 * Se suelta siempre al terminar la sesión: nunca se queda cogido sin servidor.
 */
class KeepAwake(context: Context) {
    private val power = context.applicationContext.getSystemService(PowerManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private var cpu: PowerManager.WakeLock? = null
    private var radio: WifiManager.WifiLock? = null

    @SuppressLint("WakelockTimeout")
    fun acquire() {
        if (cpu == null) {
            cpu = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG)?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        if (radio == null) {
            radio = wifi?.createWifiLock(wifiMode(), TAG)?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    fun release() {
        cpu?.let { if (it.isHeld) it.release() }
        cpu = null
        radio?.let { if (it.isHeld) it.release() }
        radio = null
    }

    // HIGH_PERF evita el ahorro de la Wi-Fi con la pantalla apagada en los Android que lo respetan;
    // en los más nuevos el sistema puede ignorarlo, y entonces no hace daño.
    @Suppress("DEPRECATION")
    private fun wifiMode(): Int = WifiManager.WIFI_MODE_FULL_HIGH_PERF

    private companion object {
        const val TAG = "sendo:servidor"
    }
}
