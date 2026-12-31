package io.github.verdux0.sendo

import android.app.Service
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import io.github.verdux0.sendo.core.server.LibraryItem
import io.github.verdux0.sendo.core.session.SessionState
import io.github.verdux0.sendo.core.session.isActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano tipo `connectedDevice` (S5-02): mantiene la sesión viva con la
 * pantalla apagada y enseña su estado en una notificación con «Detener». Se para solo cuando
 * la sesión deja de estar activa (entregada y caducada, inactiva, detenida o con error).
 */
class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val app: SendoApplication get() = application as SendoApplication

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Siempre primero startForeground: Android lo exige a los pocos segundos de arrancar.
        val session = app.session
        val started = runCatching {
            showForeground(NotificationModel.from(this, session.state.value, session.items.value))
        }
        if (started.isFailure) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            app.stopSession()
        }
        if (observer == null) {
            observer = scope.launch {
                combine(session.state, session.items) { state, items ->
                    if (state.isActive) NotificationModel.from(this@TransferService, state, items) else null
                }
                    .distinctUntilChanged()
                    .collect { model -> if (model == null) finish() else showForeground(model) }
            }
            // Con el servidor en marcha, el Wi-Fi no se duerme; en modo estación tampoco la CPU (R7-09).
            scope.launch {
                combine(session.state, app.profile) { state, profile -> state.isActive to (profile?.station == true) }
                    .distinctUntilChanged()
                    .collect { (active, station) -> if (active) holdLocks(station) else releaseLocks() }
            }
        }
        return START_NOT_STICKY
    }

    private fun showForeground(model: NotificationModel) {
        val notification = Foreground.notification(
            this,
            ACTION_STOP,
            getString(R.string.stop),
            model.title,
            model.text,
            model.percent,
        )
        Foreground.show(this, NOTIFICATION_ID, notification)
    }

    /**
     * Wi-Fi siempre activa y, en modo estación, la CPU despierta con la pantalla apagada. Consumo
     * del modo estación: pendiente de medir (prueba prevista: batería de 22.000 mAh una noche
     * entera, apuntando el porcentaje cada hora).
     */
    @Suppress("DEPRECATION")
    private fun holdLocks(station: Boolean) {
        if (wifiLock == null) wifiLock = Foreground.wifiLock(this, "sendo:servidor")
        if (station && wakeLock == null) {
            wakeLock = runCatching {
                getSystemService(
                    PowerManager::class.java,
                )?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sendo:estacion")
                    ?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
            }.getOrNull()
        }
        if (!station) {
            runCatching { wakeLock?.release() }
            wakeLock = null
        }
    }

    private fun releaseLocks() {
        runCatching { wifiLock?.release() }
        runCatching { wakeLock?.release() }
        wifiLock = null
        wakeLock = null
    }

    private fun finish() {
        releaseLocks()
        Foreground.stop(this)
    }

    override fun onDestroy() {
        scope.cancel()
        releaseLocks()
        // Si el sistema para el servicio, se cierran también red y servidor (S5-03).
        if (app.session.state.value.isActive) app.stopSession()
        super.onDestroy()
    }

    /** Lo que se ve en la notificación; si no cambia, no se vuelve a publicar. */
    private data class NotificationModel(val title: String, val text: String, val percent: Int?) {
        companion object {
            fun from(service: Service, state: SessionState, items: List<LibraryItem>): NotificationModel =
                when (state) {
                    SessionState.StartingNetwork ->
                        NotificationModel(service.getString(R.string.starting_network), "", null)

                    is SessionState.Sharing -> {
                        val title = service.resources.getQuantityString(R.plurals.sharing_files, items.size, items.size)
                        val transfer = state.transfer
                        val name = transfer?.let { t -> items.firstOrNull { it.id == t.itemId }?.file?.name }
                        if (transfer != null && name != null) {
                            val percent = transfer.total?.takeIf { it > 0 }?.let { (100 * transfer.sent / it).toInt() }
                            NotificationModel(title, service.getString(R.string.sending_file, name), percent)
                        } else {
                            val text = service.resources.getQuantityString(
                                R.plurals.downloads_count,
                                state.completedDownloads,
                                state.completedDownloads,
                            )
                            NotificationModel(title, text, null)
                        }
                    }

                    else -> NotificationModel(service.getString(R.string.app_name), "", null)
                }
        }
    }

    companion object {
        const val CHANNEL_ID = "envio"
        const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "io.github.verdux0.sendo.action.STOP"
    }
}
