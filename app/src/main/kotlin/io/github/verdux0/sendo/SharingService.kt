package io.github.verdux0.sendo

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano tipo `connectedDevice` mientras esta app comparte por referencia en otro
 * servidor (v2). Sin él, Android para la app en segundo plano y sus archivos pasan a gris para los
 * demás. La notificación dice cuántos archivos y por dónde van, con «Dejar de compartir».
 */
class SharingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val app: SendoApplication get() = application as SendoApplication

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val started = runCatching { show(app.references.active.value) }
        if (started.isFailure || intent?.action == ACTION_STOP) {
            if (intent?.action == ACTION_STOP) app.references.stop()
            finish()
            return START_NOT_STICKY
        }
        holdWifi()
        if (observer == null) {
            observer = scope.launch {
                app.references.active.collect { active -> if (active == null) finish() else show(active) }
            }
        }
        return START_NOT_STICKY
    }

    private fun show(active: ActiveReferences?) {
        val state = active?.state
        val files = state?.files ?: 0
        val text = when {
            state == null || !state.connected -> getString(R.string.refs_offline)
            state.direct -> getString(R.string.refs_direct)
            else -> getString(R.string.refs_via_server)
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, SharingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, TransferService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sendo)
            .setContentTitle(resources.getQuantityString(R.plurals.refs_sharing, files, files))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.refs_stop), stop)
            .build()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
    }

    /** Que la Wi-Fi no se duerma mientras otros pueden pedir estos archivos. */
    @Suppress("DEPRECATION")
    private fun holdWifi() {
        if (wifiLock != null) return
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = runCatching {
            getSystemService(WifiManager::class.java)?.createWifiLock(mode, "sendo:referencias")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    private fun finish() {
        runCatching { wifiLock?.release() }
        wifiLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { wifiLock?.release() }
        // Como TransferService: si el sistema para el servicio, se deja de compartir (sin él,
        // Android cerraría la app a medias y los demás verían archivos que ya no responden).
        if (app.references.active.value != null) app.references.stop()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 2
        const val ACTION_STOP = "io.github.verdux0.sendo.action.STOP_SHARING"
    }
}
