package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.data.Defaults
import io.github.verdux0.sendo.core.network.Announcement
import io.github.verdux0.sendo.core.network.BridgeTransport
import io.github.verdux0.sendo.core.network.DiscoveryRules
import io.github.verdux0.sendo.core.network.LocalNetwork
import io.github.verdux0.sendo.core.network.NetError
import io.github.verdux0.sendo.core.network.NetworkSource
import io.github.verdux0.sendo.core.network.ServerDiscovery
import io.github.verdux0.sendo.core.qr.QrSvg
import io.github.verdux0.sendo.core.qr.WifiQr
import io.github.verdux0.sendo.core.server.Directory
import io.github.verdux0.sendo.core.server.JoinInfo
import io.github.verdux0.sendo.core.server.LibraryItem
import io.github.verdux0.sendo.core.server.Owner
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.server.ServerEvent
import io.github.verdux0.sendo.core.server.ServerExtras
import io.github.verdux0.sendo.core.server.ServerHandle
import io.github.verdux0.sendo.core.server.SharedLibrary
import io.github.verdux0.sendo.core.server.TransferServer
import io.github.verdux0.sendo.core.server.UploadPolicy
import java.io.File
import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Una sesión: pide la red, arranca el servidor con una biblioteca (vacía o con los archivos que
 * ya se habían elegido) y sigue sus eventos. Después se añaden y quitan archivos sin parar nada.
 * La app la mantiene viva con un servicio en primer plano mientras [state] está activo.
 * Red, servidor y subidas se cierran siempre en `finally`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SendSession(
    private val scope: CoroutineScope,
    private val network: NetworkSource,
    private val server: TransferServer,
    /** Carpeta privada para las subidas de visitantes; sin ella no se pueden permitir. */
    private val uploadDir: File? = null,
    /** Caducidad fija del enlace; null (por defecto) para cerrar solo por inactividad o «Detener». */
    private val ttlMillis: Long? = null,
    private val idleMillis: Long = Defaults.IDLE_SHUTDOWN_MINUTES * 60_000L,
    /** Anunciar este servidor y ver los demás de la red (C5-18). */
    private val discovery: ServerDiscovery = ServerDiscovery.None,
    /** Puente entre redes por Bluetooth LE (C5-09). */
    private val bridgeTransport: BridgeTransport = BridgeTransport.None,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val currentLibrary = MutableStateFlow<SharedLibrary?>(null)

    /** Archivos de la biblioteca de la sesión en curso (vacío si no hay sesión). */
    val items: StateFlow<List<LibraryItem>> = currentLibrary
        .flatMapLatest { it?.items ?: flowOf(emptyList()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val uploadsAllowed: StateFlow<Boolean> = currentLibrary
        .flatMapLatest { it?.uploadsAllowed ?: flowOf(false) }
        .stateIn(scope, SharingStarted.Eagerly, false)

    /** Lo que hace el dueño en la app también cuenta como actividad para el apagado automático. */
    private val ownerActivity = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private var job: Job? = null

    private val currentChat = MutableStateFlow<ChatRooms?>(null)

    /**
     * Dirección con la que la app abre su propio chat (C5-05): el enlace con el pase del dueño en el
     * fragmento, que nunca viaja por la red. Null si no hay sesión con chat.
     */
    private val _hostChatUrl = MutableStateFlow<String?>(null)
    val hostChatUrl: StateFlow<String?> = _hostChatUrl.asStateFlow()

    /** Nombre del servidor y si otros pueden crear salas, para cambiarlos en marcha desde la app. */
    fun setServerName(name: String) {
        currentChat.value?.hub?.setServerName(name)
        reannounce?.invoke(name)
    }

    /** Vuelve a anunciar el servidor con otro nombre; null si no hay sesión con chat. */
    @Volatile
    private var reannounce: ((String) -> Unit)? = null

    fun setAllowRooms(allowed: Boolean) = currentChat.value?.hub?.setAllowRooms(allowed)

    private val _bridgeState = MutableStateFlow<BridgeState>(BridgeState.Off)

    /** Puente entre redes (C5-09): solo con chat y si el móvil tiene Bluetooth LE con L2CAP. */
    val bridgeState: StateFlow<BridgeState> = _bridgeState.asStateFlow()
    val bridgeSupported: Boolean get() = bridgeTransport.supported

    @Volatile
    private var bridges: BridgeLinks? = null

    /** Enseña un QR de puente y espera a otro anfitrión. Devuelve el texto del QR o null. */
    fun startBridgeHost(): String? = bridges?.host()

    /** Se une al puente de otro anfitrión con el texto de su QR. False si no vale. */
    fun joinBridge(qr: String): Boolean = bridges?.join(qr) ?: false

    fun stopBridge() {
        bridges?.stop()
    }

    /**
     * Arranca el servidor primero, con [files] (puede estar vacío). Prueba las [sources] en orden y
     * se queda con la primera que consiga red: la app pasa el hotspot propio (modo A) y, de recurso,
     * la Wi-Fi actual (modo C).
     */
    fun start(
        files: List<ServedFile> = emptyList(),
        sources: List<NetworkSource> = listOf(network),
        /** Con chat (desde la 1.1), la entrada del enlace son las salas; sin él, la galería como antes. */
        chat: ChatOptions? = null,
        /** Red del router, para enseñar su QR cuando el servidor va por una Wi-Fi existente (C5-12). */
        knownWifi: KnownWifi? = null,
    ) {
        require(sources.isNotEmpty()) { "Hace falta al menos una fuente de red" }
        job?.cancel()
        currentLibrary.value?.clear()
        val library = SharedLibrary(uploadDir?.let { UploadPolicy(it) })
        files.forEach { library.add(it, Owner.Host) }
        currentLibrary.value = library
        val rooms = chat?.let { ChatRooms(it, library, uploadDir, onActivity = { ownerActivity.tryEmit(Unit) }) }
        currentChat.value = rooms
        // Síncrono: quien arranca la sesión (y el servicio) ya la ve activa.
        _state.value = SessionState.StartingNetwork
        job = scope.launch {
            var net: LocalNetwork? = null
            var handle: ServerHandle? = null
            try {
                val acquired = try {
                    acquire(sources)
                } catch (e: CancellationException) {
                    if (e is TimeoutCancellationException) return@launch fail(SessionError.NoNetwork(e), library)
                    throw e
                } catch (e: Throwable) {
                    return@launch fail(SessionError.NoNetwork(e), library)
                }
                net = acquired.net
                val wifi = acquired.net.ssid?.let { KnownWifi(it, acquired.net.passphrase) } ?: knownWifi
                var link: String? = null
                val directory = AtomicReference(Directory())
                val extras = if (rooms == null) {
                    ServerExtras()
                } else {
                    ServerExtras(
                        chat = rooms,
                        roomLibrary = { rooms.library(it) },
                        joinInfo = { link?.let { joinInfo(wifi, it) } },
                        qrSvg = { runCatching { QrSvg.render(it) }.getOrNull() },
                        directory = { directory.get() },
                    )
                }
                // Nunca quedarse en «Preparando…»: si el servidor no arranca a tiempo, se informa.
                handle = try {
                    withTimeout(START_TIMEOUT_MILLIS) { server.start(acquired.net.ipv4, library, ttlMillis, extras) }
                } catch (e: TimeoutCancellationException) {
                    return@launch fail(SessionError.ServerFailed(e), library)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    return@launch fail(SessionError.ServerFailed(e), library)
                }
                link = handle.linkUrl
                _hostChatUrl.value = rooms?.let { "${handle.linkUrl}#pase=${it.hostKey}" }
                _state.value = SessionState.Sharing(
                    net = acquired.net,
                    wifiQr = wifi?.let { WifiQr.encode(it.ssid, it.passphrase) },
                    linkQr = handle.linkUrl,
                    fallbackFrom = acquired.fallbackFrom,
                    knownWifi = wifi,
                )
                // Mientras haya alguien conectado al chat, la sesión no se apaga por inactividad.
                val keepAlive = rooms?.let { r ->
                    launch {
                        while (true) {
                            delay(KEEPALIVE_MILLIS)
                            if (r.hub.onlineCount() > 0) ownerActivity.tryEmit(Unit)
                        }
                    }
                }
                // Anuncio en la red y directorio de servidores (C5-18); solo con chat.
                var announcement: AutoCloseable? = null
                val browsing = rooms?.let { r ->
                    val since = clock()
                    val entry = runCatching { URI(handle.linkUrl) }.getOrNull()
                    fun announce(name: String) {
                        runCatching { announcement?.close() }
                        announcement = entry?.let { u ->
                            runCatching {
                                discovery.announce(
                                    Announcement(
                                        DiscoveryRules.name(name),
                                        acquired.net.ipv4.hostAddress.orEmpty(),
                                        u.port,
                                        u.rawPath,
                                        since,
                                    ),
                                )
                            }.getOrNull()
                        }
                    }
                    announce(chat?.serverName.orEmpty())
                    reannounce = ::announce
                    launch {
                        discovery.browse().collect { found ->
                            val dir = NetworkDirectory.of(handle.linkUrl, since, found)
                            directory.set(dir)
                            r.hub.setHelpHidden(dir.helpAt != null)
                        }
                    }
                }
                val bridgeJob = SupervisorJob(coroutineContext[Job])
                bridges = rooms?.let {
                    BridgeLinks(CoroutineScope(coroutineContext + bridgeJob), bridgeTransport, it.hub, _bridgeState)
                }
                val end = try {
                    follow(handle.events, acquired.net.lost)
                } finally {
                    bridges = null
                    bridgeJob.cancel()
                    _bridgeState.value = BridgeState.Off
                    keepAlive?.cancel()
                    browsing?.cancel()
                    reannounce = null
                    runCatching { announcement?.close() }
                }
                _state.value = SessionReducer.finish(_state.value, end)
            } finally {
                withContext(NonCancellable) {
                    // El chat se olvida antes de cerrar nada: no queda ni un mensaje en memoria.
                    runCatching { rooms?.shutdown() }
                    if (currentChat.compareAndSet(rooms, null)) _hostChatUrl.value = null
                    runCatching { handle?.stop?.invoke() }
                    runCatching { net?.close?.invoke() }
                    // Las subidas de visitantes no sobreviven a la sesión.
                    runCatching { library.clear() }
                    currentLibrary.compareAndSet(library, null)
                }
            }
        }
    }

    /** Añade archivos del dueño a la sesión en curso. Devuelve false si no hay sesión. */
    fun addFiles(files: List<ServedFile>): Boolean {
        val library = currentLibrary.value ?: return false
        files.forEach { library.add(it, Owner.Host) }
        ownerActivity.tryEmit(Unit)
        return true
    }

    fun remove(itemId: String) {
        currentLibrary.value?.remove(itemId)
        ownerActivity.tryEmit(Unit)
    }

    /** Interruptor «Permitir que los visitantes suban archivos» (B4-05). */
    fun setUploadsAllowed(allowed: Boolean) {
        currentLibrary.value?.setUploadsAllowed(allowed)
        currentChat.value?.mainUploads(allowed)
        ownerActivity.tryEmit(Unit)
    }

    /** Cierra servidor y red, borra las subidas y vuelve a [SessionState.Idle]. */
    suspend fun stop() {
        job?.let {
            it.cancel()
            it.join()
        }
        job = null
        _state.value = SessionState.Idle
    }

    private fun fail(error: SessionError, library: SharedLibrary) {
        val ownFiles = library.items.value.filter { it.owner == Owner.Host }.map { it.file }
        _state.value = SessionState.Failed(error, ownFiles)
    }

    private class Acquired(val net: LocalNetwork, val fallbackFrom: Throwable?)

    /** Recurso automático (S7-03): si una fuente falla, prueba la siguiente; si todas, el primer error. */
    private suspend fun acquire(sources: List<NetworkSource>): Acquired {
        var firstError: Throwable? = null
        for (source in sources) {
            try {
                val net = withTimeout(START_TIMEOUT_MILLIS) { source.acquire() }
                return Acquired(net, firstError)
            } catch (e: TimeoutCancellationException) {
                if (firstError == null) firstError = e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (firstError == null) firstError = e as? NetError ?: NetError.Generic(e)
            }
        }
        throw firstError ?: NetError.NoNetwork()
    }

    /**
     * Sigue los eventos del servidor hasta que caduca el enlace o pasan [idleMillis] sin actividad.
     * Cuenta como actividad cualquier evento (abrir la galería, bytes enviados, subidas) y lo que
     * hace el dueño en la app.
     */
    private suspend fun follow(events: Flow<ServerEvent>, lost: Flow<Unit>): EndReason = coroutineScope {
        val ticks = merge(events, ownerActivity, lost.map { NetworkLost }).produceIn(this)
        try {
            val loop: suspend () -> EndReason = {
                var end: EndReason? = null
                while (end == null) {
                    val next = withTimeoutOrNull(idleMillis) { ticks.receiveCatching() }
                    end = when {
                        next == null -> EndReason.IDLE

                        next.isClosed -> EndReason.EXPIRED

                        next.getOrNull() === NetworkLost -> EndReason.NETWORK_LOST

                        else -> {
                            val event = next.getOrNull()
                            if (event is ServerEvent) _state.value = SessionReducer.reduce(_state.value, event)
                            if (_state.value is SessionState.Finished) EndReason.EXPIRED else null
                        }
                    }
                }
                end ?: EndReason.EXPIRED
            }
            val limit = ttlMillis
            if (limit == null) loop() else withTimeoutOrNull(limit) { loop() } ?: EndReason.EXPIRED
        } finally {
            ticks.cancel()
        }
    }

    private fun joinInfo(wifi: KnownWifi?, link: String) = JoinInfo(
        ssid = wifi?.ssid,
        passphrase = wifi?.passphrase,
        wifiQrSvg = wifi?.let { QrSvg.render(WifiQr.encode(it.ssid, it.passphrase)) },
        linkQrSvg = QrSvg.render(link),
        link = link,
    )

    /** Marca interna: el sistema ha quitado la red sobre la que se sirve. */
    private object NetworkLost

    companion object {
        /** Tiempo máximo para conseguir red (por fuente) y arrancar el servidor. */
        const val START_TIMEOUT_MILLIS = 15_000L

        private const val KEEPALIVE_MILLIS = 60_000L
    }
}
