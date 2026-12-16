package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.chat.Names
import io.github.verdux0.sendo.core.data.Defaults
import io.github.verdux0.sendo.core.network.Announcement
import io.github.verdux0.sendo.core.network.BridgeTransport
import io.github.verdux0.sendo.core.network.DiscoveryRules
import io.github.verdux0.sendo.core.network.InterfaceAddress
import io.github.verdux0.sendo.core.network.LocalNetwork
import io.github.verdux0.sendo.core.network.MdnsWire
import io.github.verdux0.sendo.core.network.NearbyInfo
import io.github.verdux0.sendo.core.network.NearbyTransport
import io.github.verdux0.sendo.core.network.NetCheck
import io.github.verdux0.sendo.core.network.NetError
import io.github.verdux0.sendo.core.network.NetMode
import io.github.verdux0.sendo.core.network.NetWatch
import io.github.verdux0.sendo.core.network.NetworkSource
import io.github.verdux0.sendo.core.network.ServerDiscovery
import io.github.verdux0.sendo.core.qr.QrSvg
import io.github.verdux0.sendo.core.qr.WifiQr
import io.github.verdux0.sendo.core.server.Beacon
import io.github.verdux0.sendo.core.server.Directory
import io.github.verdux0.sendo.core.server.JoinInfo
import io.github.verdux0.sendo.core.server.LibraryItem
import io.github.verdux0.sendo.core.server.Owner
import io.github.verdux0.sendo.core.server.PassRef
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.server.ServerEvent
import io.github.verdux0.sendo.core.server.ServerExtras
import io.github.verdux0.sendo.core.server.ServerHandle
import io.github.verdux0.sendo.core.server.SharedLibrary
import io.github.verdux0.sendo.core.server.TransferServer
import io.github.verdux0.sendo.core.server.UploadPolicy
import java.io.File
import java.net.Inet4Address
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    /** Anunciar este servidor por mDNS (C5-18). */
    private val discovery: ServerDiscovery = ServerDiscovery.None,
    /**
     * Ver los demás servidores de la red (C5-18, R7-07). Por defecto sin preguntar a nadie
     * (pruebas); la app pasa el suyo, el mismo con el que busca servidores antes de crear uno.
     */
    private val finder: ServerFinder = ServerFinder(discovery, fetch = { null }),
    /** Puente entre redes por Bluetooth LE (C5-09). */
    private val bridgeTransport: BridgeTransport = BridgeTransport.None,
    /** Baliza de «servidores cercanos» por Bluetooth LE (v2, fase 5a). */
    private val nearby: NearbyTransport = NearbyTransport.None,
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * Interfaces de red del móvil para vigilar la IP del servidor (R7-01). Null: no se vigila
     * (pruebas); la app pasa `InterfaceResolver::systemCandidates`.
     */
    private val interfaces: (() -> List<InterfaceAddress>)? = null,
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

    /** Lo que hace el host en la app también cuenta como actividad para el apagado automático. */
    private val ownerActivity = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private var job: Job? = null

    private val currentChat = MutableStateFlow<ChatRooms?>(null)

    /** Nombre del servidor y si otros pueden crear salas, para cambiarlos en marcha desde la app. */
    fun setServerName(name: String) {
        currentChat.value?.hub?.setServerName(name)
        reannounce?.invoke(name)
    }

    /** Vuelve a anunciar el servidor con otro nombre; null si no hay sesión con chat. */
    @Volatile
    private var reannounce: ((String) -> Unit)? = null

    /** En la red del local se ignora: allí todos pueden crear salas (R7-08). */
    fun setAllowRooms(allowed: Boolean) {
        // v2: quien hereda el servidor no cambia los ajustes del host.
        val rooms = currentChat.value?.takeIf { !it.restored } ?: return
        rooms.hub.setAllowRooms(allowed || onLocalNetwork())
    }

    /** La sesión sirve en la red del local (misma Wi-Fi), donde hay un solo servidor (R7). */
    private fun onLocalNetwork(): Boolean = (_state.value as? SessionState.Sharing)?.net?.mode == NetMode.SAME_WIFI

    /** Modo estación (R7-09): un móvil fijo junto al router; la sesión no se apaga por inactividad. */
    @Volatile
    var station: Boolean = false

    private val allowVisitors = MutableStateFlow(false)

    /**
     * Si los de otros servidores cercanos pueden visitar este (v2, fase 5a): la baliza da entonces
     * la Wi-Fi para entrar. Sin permiso, solo dice el nombre y la gente.
     */
    fun setAllowVisitors(allowed: Boolean) {
        allowVisitors.value = allowed
    }

    /** Lo que la baliza cuenta de este servidor ahora. */
    private fun nearbyInfo(name: String, visitors: Boolean): NearbyInfo {
        val sharing = _state.value as? SessionState.Sharing
        val rooms = currentChat.value
        // Quien hereda un servidor no abre la puerta: eso lo decide el host (v2, fase 4).
        val open = visitors && rooms?.restored != true
        return NearbyInfo(
            name = name,
            people = rooms?.hub?.onlineCount() ?: 0,
            visitors = open,
            ssid = sharing?.knownWifi?.ssid,
            wifiQr = sharing?.wifiQr.takeIf { open },
        )
    }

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
        /** Esta sesión toma el relevo de otro servidor (R7-12): mismo token y misma antigüedad. */
        takeover: Takeover? = null,
        /**
         * Reactiva un servidor parado de este móvil ([resumable], v2): mismo enlace, el chat de antes
         * (sobre [chat], con los ajustes de ahora) y los archivos del host de cada sala.
         */
        resume: Resume? = null,
    ) {
        require(sources.isNotEmpty()) { "Hace falta al menos una fuente de red" }
        // Lo guardado se usa una vez: o se reactiva ahora, o se empieza de cero y se olvida.
        _resumable.value = null
        // La sesión anterior termina antes de que la nueva toque red o disco: su cierre borra la
        // carpeta de subidas y deja a cero el estado compartido, y no debe pisar a la nueva.
        val previous = job
        previous?.cancel()
        currentLibrary.value?.clear()
        val library = SharedLibrary(uploadDir?.let { UploadPolicy(it) })
        (resume?.hostFiles?.get(MAIN_FILES).orEmpty() + files).forEach { library.add(it, Owner.Host) }
        currentLibrary.value = library
        // Al reactivar, el chat parte de la copia guardada y este móvil sigue siendo su host.
        val options = if (resume?.snapshot != null) chat?.copy(restore = resume.snapshot, own = true) else chat
        val rooms = options?.let { ChatRooms(it, library, uploadDir, onActivity = { ownerActivity.tryEmit(Unit) }) }
        // Al reactivar, cada sala de la copia ya tiene su biblioteca: vuelven los archivos del host.
        resume?.hostFiles?.forEach { (room, list) ->
            if (room != MAIN_FILES) rooms?.library(room)?.let { lib -> list.forEach { lib.add(it, Owner.Host) } }
        }
        currentChat.value = rooms
        // Síncrono: quien arranca la sesión (y el servicio) ya la ve activa.
        _state.value = SessionState.StartingNetwork
        _handoff.value = null
        job = scope.launch {
            previous?.join()
            // El cierre de la sesión anterior pudo guardar su estado: ya no vale, esta lo sustituye.
            _resumable.value = null
            // De esta sesión: la siguiente no lo cambia mientras esta aún se cierra. Lo leen también
            // las peticiones del relevo, desde los hilos del servidor.
            val localNetwork = AtomicBoolean(false)
            var yieldTo: String? = null
            var net: LocalNetwork? = null
            val live = AtomicReference<ServerHandle?>(null)
            var startedAt = 0L
            var modeUsed: NetMode? = null
            // Fuera del `try`: el cierre lo guarda para reactivar con el nombre de ese momento.
            val serverName = AtomicReference(options?.serverName.orEmpty())
            // Sucesores del relevo (R7-12); tras un relevo, los que iban detrás conservan su puesto.
            val desk = RelayDesk(clock).also { d -> takeover?.let { d.seed(it.next) } }
            try {
                val acquired = try {
                    acquire(sources)
                } catch (e: CancellationException) {
                    if (e is TimeoutCancellationException) {
                        return@launch fail(SessionError.NoNetwork(e), library, resume)
                    }
                    throw e
                } catch (e: Throwable) {
                    return@launch fail(SessionError.NoNetwork(e), library, resume)
                }
                net = acquired.net
                // La red puede cambiar de IP mientras dura la sesión (R7-01): todo lo que depende de
                // ella se lee de aquí, nunca de `acquired`.
                var current: LocalNetwork = acquired.net
                val wifiNow =
                    AtomicReference(acquired.net.ssid?.let { KnownWifi(it, acquired.net.passphrase) } ?: knownWifi)
                val wifi = wifiNow.get()
                val directory = AtomicReference(Directory())
                val since = takeover?.since?.takeIf { it > 0 } ?: resume?.since ?: clock()
                currentDesk = desk
                val extras = if (rooms == null) {
                    ServerExtras()
                } else {
                    ServerExtras(
                        chat = rooms,
                        roomLibrary = { rooms.library(it) },
                        joinInfo = { live.get()?.linkUrl?.let { joinInfo(wifiNow.get(), it) } },
                        qrSvg = { runCatching { QrSvg.render(it) }.getOrNull() },
                        directory = { directory.get() },
                        beacon = {
                            live.get()?.linkUrl?.let { l ->
                                runCatching { URI(l).rawPath }.getOrNull()
                                    ?.let { Beacon(DiscoveryRules.name(serverName.get()), it, since) }
                            }
                        },
                        relay = { body, ip ->
                            if (!localNetwork.get()) {
                                null
                            } else {
                                relayAnswer(
                                    rooms,
                                    desk,
                                    body,
                                    ip,
                                    since,
                                    serverName.get(),
                                )
                            }
                        },
                        passOf = { key -> rooms.hub.passOf(key)?.let { PassRef(it.id, it.nick) } },
                        hostPass = { rooms.hub.passOf(rooms.hostKey)?.let { PassRef(it.id, it.nick) } },
                    )
                }
                // Nunca quedarse en «Preparando…»: si el servidor no arranca a tiempo, se informa.
                val first = try {
                    withTimeout(START_TIMEOUT_MILLIS) {
                        server.start(acquired.net.ipv4, library, ttlMillis, extras, takeover?.token ?: resume?.token)
                    }
                } catch (e: TimeoutCancellationException) {
                    return@launch fail(SessionError.ServerFailed(e), library, resume)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    return@launch fail(SessionError.ServerFailed(e), library, resume)
                }
                live.set(first)
                currentToken = first.token
                startedAt = since
                modeUsed = acquired.net.mode
                // Los eventos de todos los servidores de la sesión (uno, o varios si la IP cambia) van aquí.
                val serverEvents = MutableSharedFlow<ServerEvent>(extraBufferCapacity = EVENT_BUFFER)
                var forward = launch { first.events.collect { serverEvents.emit(it) } }
                // Fin por la red: el sistema la apagó o desapareció (R7-01).
                val netEnd = MutableStateFlow<EndReason?>(null)
                _state.value = SessionState.Sharing(
                    net = acquired.net,
                    wifiQr = wifi?.let { WifiQr.encode(it.ssid, it.passphrase) },
                    linkQr = first.linkUrl,
                    fallbackFrom = acquired.fallbackFrom,
                    knownWifi = wifi,
                    hostChatUrl = rooms?.let { "${first.linkUrl}#pase=${it.hostKey}" },
                    inheritedFrom = rooms?.inheritedFrom,
                )
                // Mientras haya alguien conectado al chat, la sesión no se apaga por inactividad.
                val keepAlive = rooms?.let { r ->
                    launch {
                        while (true) {
                            delay(KEEPALIVE_MILLIS)
                            // En modo estación no se apaga nunca por inactividad (R7-09).
                            if (station || r.hub.onlineCount() > 0) ownerActivity.tryEmit(Unit)
                        }
                    }
                }
                // Las páginas saben siempre quién tomaría el relevo, por si este servidor cae (R7-12).
                val relayList = rooms?.let { r ->
                    launch {
                        while (true) {
                            r.hub.setRelayHosts(if (localNetwork.get()) desk.hosts() else emptyList())
                            delay(RELAY_REFRESH_MILLIS)
                        }
                    }
                }
                // Anuncio en la red y directorio de servidores (C5-18); solo con chat.
                var announcement: AutoCloseable? = null
                var hostAnnouncement: AutoCloseable? = null
                fun announce(name: String) {
                    serverName.set(name)
                    runCatching { announcement?.close() }
                    runCatching { hostAnnouncement?.close() }
                    val entry = runCatching { URI(live.get()?.linkUrl.orEmpty()) }.getOrNull()
                    // v2: además, `nombre.local` (un extra; el enlace y el QR siguen por IP).
                    val host = MdnsWire.host(Names.hostLabel(name))
                    hostAnnouncement = if (host != null && entry != null) {
                        runCatching { discovery.announceHost(host, current.ipv4) }.getOrNull()
                    } else {
                        null
                    }
                    val address = if (hostAnnouncement != null && entry != null) "http://$host:${entry.port}" else null
                    _state.update { if (it is SessionState.Sharing) it.copy(localAddress = address) else it }
                    announcement = entry?.let { u ->
                        runCatching {
                            discovery.announce(
                                Announcement(
                                    DiscoveryRules.name(name),
                                    current.ipv4.hostAddress.orEmpty(),
                                    u.port,
                                    u.rawPath,
                                    since,
                                ),
                            )
                        }.getOrNull()
                    }
                }
                // En la red del local todos pueden crear salas: el interruptor es solo del punto Wi-Fi (R7-08).
                localNetwork.set(acquired.net.mode == NetMode.SAME_WIFI)
                if (rooms?.restored == false) {
                    rooms.hub.setAllowRooms(options?.allowRooms != false || localNetwork.get())
                }
                val browsing = rooms?.let { r ->
                    announce(serverName.get())
                    reannounce = ::announce
                    launch {
                        // En la red del local también se barre la subred mientras se puede ceder el
                        // sitio: con un router que no deja pasar mDNS, la regla sigue valiendo.
                        val self = current.ipv4.takeIf { localNetwork.get() }
                        finder.watch(self, sweepForMillis = YIELD_WINDOW_MILLIS).collect { found ->
                            val dir = NetworkDirectory.of(live.get()?.linkUrl.orEmpty(), since, found, currentToken)
                            directory.set(dir)
                            r.hub.setHelpHidden(dir.helpAt != null)
                            // R7-07: en la red del local solo hay un servidor. Si otro más antiguo
                            // aparece justo al crear este y aún no ha entrado nadie, este cede.
                            val older = dir.helpAt
                            val young = clock() - since < YIELD_WINDOW_MILLIS
                            if (localNetwork.get() && older != null && young && r.hub.onlineCount() <= 1) {
                                yieldTo = older
                                netEnd.value = EndReason.YIELDED
                            }
                        }
                    }
                }

                /** Arranca el servidor en [ip] con el mismo token, chat y biblioteca. False si no puede. */
                suspend fun moveTo(ip: Inet4Address): Boolean {
                    val old = live.get() ?: return false
                    forward.cancel()
                    attempt { old.stop() }
                    val moved = try {
                        withTimeout(START_TIMEOUT_MILLIS) { server.start(ip, library, ttlMillis, extras, old.token) }
                    } catch (e: CancellationException) {
                        if (e is TimeoutCancellationException) return false
                        throw e
                    } catch (e: Throwable) {
                        return false
                    }
                    live.set(moved)
                    forward = launch { moved.events.collect { serverEvents.emit(it) } }
                    current = current.copy(ipv4 = ip)
                    _state.update {
                        if (it is SessionState.Sharing) {
                            it.copy(
                                net = current,
                                linkQr = moved.linkUrl,
                                hostChatUrl = rooms?.let { r -> "${moved.linkUrl}#pase=${r.hostKey}" },
                            )
                        } else {
                            it
                        }
                    }
                    if (rooms != null) announce(serverName.get())
                    ownerActivity.tryEmit(Unit)
                    return true
                }

                // Mientras se reinicia la red propia (v2), su apagado no es el fin de la sesión.
                var restarting = false
                var stoppedWatch = launch { acquired.net.stopped.collect { netEnd.value = EndReason.NETWORK_LOST } }

                /*
                 * Ajustes › Red (v2): vuelve a crear la red propia con el nombre y la contraseña que
                 * den ahora sus ajustes. Mismo enlace y mismo chat; quien estaba conectado tiene que
                 * volver a entrar en la Wi-Fi nueva. False si no es red propia o no se pudo.
                 */
                restartNet = restart@{
                    if (current.mode != NetMode.HOTSPOT_LOCAL) return@restart false
                    restarting = true
                    try {
                        stoppedWatch.cancel()
                        runCatching { net?.close?.invoke() }
                        val fresh = try {
                            withTimeout(START_TIMEOUT_MILLIS) { acquired.source.acquire() }
                        } catch (e: CancellationException) {
                            if (e !is TimeoutCancellationException) throw e
                            null
                        } catch (e: Throwable) {
                            null
                        }
                        if (fresh == null) {
                            netEnd.value = EndReason.NETWORK_LOST
                            return@restart false
                        }
                        net = fresh
                        stoppedWatch = launch { fresh.stopped.collect { netEnd.value = EndReason.NETWORK_LOST } }
                        current = fresh
                        val known = fresh.ssid?.let { KnownWifi(it, fresh.passphrase) }
                        wifiNow.set(known)
                        if (!moveTo(fresh.ipv4)) {
                            netEnd.value = EndReason.NETWORK_LOST
                            return@restart false
                        }
                        _state.update {
                            if (it is SessionState.Sharing) {
                                it.copy(
                                    wifiQr = known?.let { k ->
                                        WifiQr.encode(k.ssid, k.passphrase)
                                    },
                                    knownWifi = known,
                                )
                            } else {
                                it
                            }
                        }
                        true
                    } finally {
                        restarting = false
                    }
                }

                val watch = launch {
                    val read = interfaces ?: return@launch
                    var misses = 0
                    while (true) {
                        delay(NetWatch.INTERVAL_MILLIS)
                        if (restarting) continue
                        val seen = runCatching { read() }.getOrNull() ?: continue
                        val check = NetWatch.check(current.ipv4, current.mode, seen)
                        if (check == NetCheck.Same) {
                            misses = 0
                            continue
                        }
                        if (++misses < NetWatch.CONFIRMATIONS) continue
                        misses = 0
                        val ok = check is NetCheck.Moved && moveTo(check.ipv4)
                        if (!ok) netEnd.value = EndReason.NETWORK_LOST
                    }
                }
                // v2, fase 5a: baliza para los servidores cercanos. Si falla (sin Bluetooth o sin
                // permiso), se reintenta cada poco: puede que lo activen después.
                val beaconId = "%08x".format(java.security.SecureRandom().nextInt())
                val beacon = launch {
                    allowVisitors.collectLatest { visitors ->
                        while (true) {
                            attempt {
                                nearby.advertise(beaconId, visitors) {
                                    nearbyInfo(serverName.get(), visitors)
                                }.collect {}
                            }
                            delay(BEACON_RETRY_MILLIS)
                        }
                    }
                }
                val bridgeJob = SupervisorJob(coroutineContext[Job])
                bridges = rooms?.let {
                    BridgeLinks(CoroutineScope(coroutineContext + bridgeJob), bridgeTransport, it.hub, _bridgeState)
                }
                val end = try {
                    follow(serverEvents, netEnd.filterNotNull())
                } finally {
                    restartNet = null
                    beacon.cancel()
                    stoppedWatch.cancel()
                    watch.cancel()
                    forward.cancel()
                    bridges = null
                    bridgeJob.cancel()
                    _bridgeState.value = BridgeState.Off
                    keepAlive?.cancel()
                    relayList?.cancel()
                    browsing?.cancel()
                    reannounce = null
                    runCatching { announcement?.close() }
                    runCatching { hostAnnouncement?.close() }
                }
                _state.value = SessionReducer.finish(_state.value, end, yieldTo.takeIf { end == EndReason.YIELDED })
            } finally {
                withContext(NonCancellable) {
                    val moving = localNetwork.get() && (desk.handoff || desk.hasFollowers())
                    // Aviso a las páginas (R7-12): o sigue otro móvil, o el servidor se ha cerrado.
                    if (rooms != null && live.get() != null) {
                        runCatching { rooms.hub.announceEnd(moving) }
                        delay(END_NOTICE_MILLIS)
                    }
                    // v2: se guarda en memoria para reactivarlo, salvo si otro siguió con él (relevo
                    // o cesión), si este móvil solo heredaba el servidor o si nunca llegó a arrancar.
                    val handle = live.get()
                    val mode = modeUsed
                    if (handle != null && mode != null && !moving && yieldTo == null && rooms?.restored != true) {
                        runCatching { saveForResume(handle.token, startedAt, mode, serverName.get(), rooms, library) }
                    }
                    if (currentDesk === desk) currentDesk = null
                    // El chat se olvida antes de cerrar nada: no queda ni un mensaje en memoria.
                    runCatching { rooms?.shutdown() }
                    currentChat.compareAndSet(rooms, null)
                    runCatching { live.get()?.stop?.invoke() }
                    runCatching { net?.close?.invoke() }
                    // Las subidas de visitantes no sobreviven a la sesión.
                    runCatching { library.clear() }
                    currentLibrary.compareAndSet(library, null)
                }
            }
        }
    }

    /**
     * Añade archivos del host a la sesión en curso, sin copiarlos; con [room], a la biblioteca de
     * esa sala (v2: «Subir archivos» de su galería). Devuelve false si no hay sesión o sala.
     */
    fun addFiles(files: List<ServedFile>, room: String = ""): Boolean {
        val main = currentLibrary.value ?: return false
        val library = if (room.isEmpty()) main else currentChat.value?.library(room) ?: return false
        files.forEach { library.add(it, Owner.Host) }
        ownerActivity.tryEmit(Unit)
        return true
    }

    fun remove(itemId: String) {
        currentLibrary.value?.remove(itemId)
        ownerActivity.tryEmit(Unit)
    }

    @Volatile
    private var restartNet: (suspend () -> Boolean)? = null

    /** Rehace la red propia con sus ajustes actuales (v2, Ajustes › Red). False si no se puede. */
    suspend fun restartOwnNetwork(): Boolean = restartNet?.invoke() ?: false

    /** Cuántas personas hay en el chat, sin contar al anfitrión (para avisar antes de cortarles la red). */
    fun othersOnline(): Int = ((currentChat.value?.hub?.onlineCount() ?: 0) - 1).coerceAtLeast(0)

    /** Interruptor «Permitir que los visitantes suban archivos» (B4-05). */
    fun setUploadsAllowed(allowed: Boolean) {
        if (currentChat.value?.restored == true) return
        currentLibrary.value?.setUploadsAllowed(allowed)
        currentChat.value?.uploadsDefault(allowed)
        ownerActivity.tryEmit(Unit)
    }

    @Volatile
    private var currentDesk: RelayDesk? = null

    @Volatile
    private var currentToken: String? = null

    private val _handoff = MutableStateFlow<Handoff?>(null)

    /** A quién cedió el sitio el último «Detener» (R7-12); null si nadie siguió. */
    val handoff: StateFlow<Handoff?> = _handoff.asStateFlow()

    /**
     * Cierra servidor y red, borra las subidas y vuelve a [SessionState.Idle]. En la red del local,
     * si hay otra app conectada, antes le cede el sitio (R7-12) y espera a que se entere.
     */
    suspend fun stop() {
        val desk = currentDesk
        _handoff.value = null
        // Una sola lectura: entre dos, el primer sucesor podría caducar y quedar la lista vacía.
        val next = if (onLocalNetwork()) desk?.hosts()?.firstOrNull() else null
        if (desk != null && next != null) {
            val token = currentToken
            if (token != null) {
                _handoff.value = Handoff(next, token, currentChat.value?.hostKey)
            }
            desk.startHandoff()
            withTimeoutOrNull(HANDOFF_WAIT_MILLIS) {
                while (!desk.firstKnows()) delay(HANDOFF_CHECK_MILLIS)
            }
        }
        job?.let {
            it.cancel()
            it.join()
        }
        job = null
        _state.value = SessionState.Idle
    }

    private fun fail(error: SessionError, library: SharedLibrary, resume: Resume?) {
        val ownFiles = library.items.value.filter { it.owner == Owner.Host }.map { it.file }
        // Si se intentaba reactivar, lo guardado sigue ahí para reintentarlo con otra red.
        if (resume != null) _resumable.value = resume
        _state.value = SessionState.Failed(error, ownFiles, resuming = resume != null)
    }

    private val _resumable = MutableStateFlow<Resume?>(null)

    /**
     * El último servidor de este móvil que se paró (por «Detener», inactividad o porque se fue la
     * red), listo para reactivarlo con [start]; null si no hay. Solo en memoria (v2).
     */
    val resumable: StateFlow<Resume?> = _resumable.asStateFlow()

    /** Olvida el servidor parado (al empezar uno de cero sin reactivarlo). */
    fun forgetResumable() {
        _resumable.value = null
    }

    /** Guarda lo necesario para reactivar: antes de que el cierre lo borre todo. */
    private fun saveForResume(
        token: String,
        since: Long,
        mode: NetMode,
        name: String,
        rooms: ChatRooms?,
        library: SharedLibrary,
    ) {
        val files = buildMap {
            put(MAIN_FILES, library.items.value.filter { it.owner == Owner.Host }.map { it.file })
            rooms?.roomHostFiles()?.let { putAll(it) }
        }
        _resumable.value = Resume(
            name = name,
            mode = mode,
            stoppedAt = clock(),
            rooms = rooms?.roomCount() ?: 0,
            files = files.values.sumOf { it.size },
            token = token,
            since = since,
            snapshot = rooms?.hub?.snapshot(),
            hostFiles = files,
        )
    }

    private class Acquired(val net: LocalNetwork, val fallbackFrom: Throwable?, val source: NetworkSource)

    /** Recurso automático (S7-03): si una fuente falla, prueba la siguiente; si todas, el primer error. */
    private suspend fun acquire(sources: List<NetworkSource>): Acquired {
        var firstError: Throwable? = null
        for (source in sources) {
            try {
                val net = withTimeout(START_TIMEOUT_MILLIS) { source.acquire() }
                return Acquired(net, firstError, source)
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
     * hace el host en la app.
     */
    private suspend fun follow(events: Flow<ServerEvent>, ends: Flow<EndReason>): EndReason = coroutineScope {
        val ticks = merge(events, ownerActivity, ends).produceIn(this)
        try {
            val loop: suspend () -> EndReason = {
                var end: EndReason? = null
                while (end == null) {
                    val next = withTimeoutOrNull(idleMillis) { ticks.receiveCatching() }
                    end = when {
                        next == null -> EndReason.IDLE

                        next.isClosed -> EndReason.EXPIRED

                        next.getOrNull() is EndReason -> next.getOrNull() as EndReason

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

    /** Respuesta a una app que se apunta para el relevo (R7-12). */
    private fun relayAnswer(
        rooms: ChatRooms,
        desk: RelayDesk,
        body: String,
        ip: String,
        since: Long,
        name: String,
    ): String? {
        val req = RelayWire.parseRequest(body) ?: return null
        if (!RelayWire.IPV4.matches(ip)) return null
        // Solo cuenta quien está de verdad en el chat (su página conectada con ese nickname).
        val rank = if (rooms.hub.isOnline(req.nick)) desk.register(req.id, ip) else 0
        val hosts = desk.hosts()
        rooms.hub.setRelayHosts(hosts)
        val snapshot = if (rank > 0) rooms.hub.snapshot() else null
        val hash = snapshot?.let(RelayWire::hash)
        return RelayWire.answer(
            RelayWire.Answer(
                rank = rank,
                handoff = desk.handoff,
                hosts = hosts,
                since = since,
                name = name,
                hash = hash,
                snapshot = snapshot?.takeIf { hash != req.hash },
            ),
        )
    }

    private fun joinInfo(wifi: KnownWifi?, link: String) = JoinInfo(
        ssid = wifi?.ssid,
        passphrase = wifi?.passphrase,
        wifiQrSvg = wifi?.let { QrSvg.render(WifiQr.encode(it.ssid, it.passphrase)) },
        linkQrSvg = QrSvg.render(link),
        link = link,
    )

    companion object {
        /** Clave de los archivos de la biblioteca de la sesión en [Resume.hostFiles]. */
        private const val MAIN_FILES = ""

        private const val BEACON_RETRY_MILLIS = 30_000L

        /** Tiempo máximo para conseguir red (por fuente) y arrancar el servidor. */
        const val START_TIMEOUT_MILLIS = 15_000L

        private const val KEEPALIVE_MILLIS = 60_000L
        private const val EVENT_BUFFER = 64

        /** Un servidor recién creado cede ante otro más antiguo solo durante este rato (R7-07). */
        const val YIELD_WINDOW_MILLIS = 2 * 60_000L

        private const val RELAY_REFRESH_MILLIS = 5_000L

        /** Lo que espera «Detener» a que el sucesor se entere antes de apagar (R7-12). */
        const val HANDOFF_WAIT_MILLIS = 4_000L
        private const val HANDOFF_CHECK_MILLIS = 100L
        private const val END_NOTICE_MILLIS = 300L
    }
}
