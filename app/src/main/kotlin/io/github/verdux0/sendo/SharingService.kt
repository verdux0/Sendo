package io.github.verdux0.sendo

import android.app.Service
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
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
        val title = resources.getQuantityString(R.plurals.refs_sharing, files, files)
        val notification = Foreground.notification(this, ACTION_STOP, getString(R.string.refs_stop), title, text)
        Foreground.show(this, NOTIFICATION_ID, notification)
    }

    /** Que la Wi-Fi no se duerma mientras otros pueden pedir estos archivos. */
    private fun holdWifi() {
        if (wifiLock == null) wifiLock = Foreground.wifiLock(this, "sendo:referencias")
    }

    private fun finish() {
        runCatching { wifiLock?.release() }
        wifiLock = null
        Foreground.stop(this)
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
