package io.github.verdux0.sendo

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Lo común de los dos servicios en primer plano (servidor y compartir por referencia): su
 * notificación fija con «abrir» y «parar», el arranque como `connectedDevice` y que la Wi-Fi no se
 * duerma mientras otros pueden pedir archivos.
 */
internal object Foreground {
    /** La notificación de [service]: abre la app al tocarla y manda [stopAction] al pulsar [stopLabel]. */
    fun notification(
        service: Service,
        stopAction: String,
        stopLabel: String,
        title: String,
        text: String,
        percent: Int? = null,
    ): Notification {
        val open = PendingIntent.getActivity(
            service,
            0,
            Intent(service, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            service,
            1,
            Intent(service, service.javaClass).setAction(stopAction),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(service, TransferService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sendo)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply { percent?.let { setProgress(100, it, false) } }
            .addAction(0, stopLabel, stop)
            .build()
    }

    /** Pone [service] en primer plano, siempre como `connectedDevice` (nunca `dataSync`). */
    fun show(service: Service, id: Int, notification: Notification) {
        ServiceCompat.startForeground(service, id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    /** Quita la notificación y para [service]. */
    fun stop(service: Service) {
        ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE)
        service.stopSelf()
    }

    /**
     * Bloqueo para que la Wi-Fi no se duerma; null si no se pudo. HIGH_PERF deja de hacer efecto en
     * Android 14; allí LOW_LATENCY solo vale con la pantalla encendida.
     */
    @Suppress("DEPRECATION")
    fun wifiLock(context: Context, tag: String): WifiManager.WifiLock? {
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        return runCatching {
            context.getSystemService(WifiManager::class.java)?.createWifiLock(mode, tag)?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }
}
