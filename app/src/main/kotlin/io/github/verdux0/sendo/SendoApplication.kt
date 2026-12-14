package io.github.verdux0.sendo

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.verdux0.sendo.core.data.NetworkSettings
import io.github.verdux0.sendo.core.data.NetworkSettingsStore
import io.github.verdux0.sendo.core.data.Profile
import io.github.verdux0.sendo.core.data.ProfileStore
import io.github.verdux0.sendo.core.network.BleBridgeTransport
import io.github.verdux0.sendo.core.network.BleNearbyTransport
import io.github.verdux0.sendo.core.network.FoundServer
import io.github.verdux0.sendo.core.network.HotspotCredentialRules
import io.github.verdux0.sendo.core.network.InterfaceResolver
import io.github.verdux0.sendo.core.network.LocalOnlyHotspotSource
import io.github.verdux0.sendo.core.network.NearbyInfo
import io.github.verdux0.sendo.core.network.NearbyTransport
import io.github.verdux0.sendo.core.network.NetMode
import io.github.verdux0.sendo.core.network.NetworkSource
import io.github.verdux0.sendo.core.network.NsdDiscovery
import io.github.verdux0.sendo.core.network.SameWifiSource
import io.github.verdux0.sendo.core.network.SeenBeacon
import io.github.verdux0.sendo.core.network.SendoBeacon
import io.github.verdux0.sendo.core.network.ServerDiscovery
import io.github.verdux0.sendo.core.network.SubnetProbe
import io.github.verdux0.sendo.core.qr.JoinTarget
import io.github.verdux0.sendo.core.server.ContentUriFile
import io.github.verdux0.sendo.core.server.KtorTransferServer
import io.github.verdux0.sendo.core.server.LibraryItem
import io.github.verdux0.sendo.core.server.Owner
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.session.ChatOptions
import io.github.verdux0.sendo.core.session.Handoff
import io.github.verdux0.sendo.core.session.RelayFollower
import io.github.verdux0.sendo.core.session.SendSession
import io.github.verdux0.sendo.core.session.SessionState
import io.github.verdux0.sendo.core.session.Takeover
import io.github.verdux0.sendo.core.session.isActive
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Cómo consigue red la sesión. */
enum class SendMode {
    /** Modo A: el móvil crea su propia red; si no puede, pasa solo a la Wi-Fi actual. */
    OWN_NETWORK,

    /** Modo C: la Wi-Fi o el punto de acceso que ya hay. */
    SAME_WIFI,
}

/** Qué hay en la Wi-Fi actual (v2, fase 1): se busca en segundo plano desde que se abre la app. */
sealed interface LocalLookup {
    data object Searching : LocalLookup

    /** No hay servidor. [onWifi]: hay Wi-Fi, así que se puede crear uno en ella. */
    data class None(val onWifi: Boolean) : LocalLookup

    data class Found(val server: FoundServer) : LocalLookup
}

/** Archivos recibidos desde «Compartir» de otra app, a la espera de elegir cómo compartirlos. */
data class SharedOffer(val files: List<ServedFile>)

/**
 * Dueña de la sesión. La sesión vive aquí y [TransferService] la mantiene viva en primer plano;
 * la interfaz solo la observa. Sin Hilt de momento: con un único servicio basta con pedirla a la
 * aplicación.
 */
class SendoApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val sameWifi by lazy { SameWifiSource() }
    private val ownNetwork by lazy {
        LocalOnlyHotspotSource(this, preferred = {
            _network.value.let { HotspotCredentialRules.resolve(it.name, it.password) }
        })
    }

    private val networkStore by lazy { NetworkSettingsStore(this) }

    /** Servidores Sendo de la misma red (C5-18): anuncia el propio y encuentra los demás. */
    val discovery: ServerDiscovery by lazy { NsdDiscovery(this) }
    private val profileStore by lazy { ProfileStore(this) }

    private val _profile = MutableStateFlow<Profile?>(null)

    /** El pase (nickname) y lo que el dueño decide de su servidor; null hasta leerlo del móvil. */
    val profile: StateFlow<Profile?> = _profile.asStateFlow()

    private val _network = MutableStateFlow(NetworkSettings())

    /** Nombre y contraseña elegidos para la red propia (vacíos: Android los elige). */
    val network: StateFlow<NetworkSettings> = _network.asStateFlow()

    /** Carpeta privada de las subidas de visitantes (B4-05); se vacía al terminar cada sesión. */
    private val uploadDir: File by lazy { File(filesDir, "subidas") }

    val session: SendSession by lazy {
        SendSession(
            scope = appScope,
            network = sameWifi,
            server = KtorTransferServer(SendoBeacon.PORTS),
            uploadDir = uploadDir,
            discovery = discovery,
            bridgeTransport = BleBridgeTransport(this),
            nearby = nearbyTransport,
            interfaces = InterfaceResolver::systemCandidates,
        )
    }

    private val persisted: MutableSet<Uri> = ConcurrentHashMap.newKeySet()

    /** Balizas de los servidores cercanos por Bluetooth LE (v2, fase 5a). */
    private val nearbyTransport: NearbyTransport by lazy { BleNearbyTransport(this) }

    val nearbySupported: Boolean get() = nearbyTransport.supported

    /**
     * Servidores cercanos mientras se mire (v2, fase 5a): las balizas que se ven y, de cada una,
     * sus detalles (se piden al verla y cada [NEARBY_REFRESH_MILLIS]). Vacía si no hay Bluetooth
     * o permiso; se para al dejar de recogerla.
     */
    fun nearbyServers(): Flow<List<NearbyServer>> = channelFlow {
        val details = ConcurrentHashMap<String, Pair<NearbyInfo, Long>>()
        val asking = ConcurrentHashMap.newKeySet<String>()
        var last: List<SeenBeacon> = emptyList()
        fun publish() {
            trySend(
                last.mapNotNull { seen ->
                    details[seen.beacon.id]?.first?.let { NearbyServer(seen.beacon, it, seen.rssi) }
                },
            )
        }
        nearbyTransport.scan().catch { send(emptyList()) }.collect { beacons ->
            last = beacons
            val now = System.currentTimeMillis()
            beacons.forEach { seen ->
                val id = seen.beacon.id
                val fresh = details[id]?.let { now - it.second < NEARBY_REFRESH_MILLIS } == true
                if (fresh || !asking.add(id)) return@forEach
                launch(Dispatchers.IO) {
                    nearbyTransport.ask(seen.beacon)?.let { details[id] = it to System.currentTimeMillis() }
                    asking.remove(id)
                    publish()
                }
            }
            publish()
        }
    }

    /** Historial de lo compartido por red (v2, fase 4): permisos, no copias. */
    val history: SharedHistory by lazy { SharedHistory(this) }

    /** Lo que esta app comparte por referencia en el servidor de otro (v2). */
    val references: ReferenceSharing by lazy {
        ReferenceSharing(this, appScope, nick = { _profile.value?.nick.orEmpty() }, history = history)
    }

    private val _hostReshare = MutableStateFlow(0)

    /**
     * Al crear un servidor en una Wi-Fi donde ya se compartían archivos como anfitrión: cuántos
     * se pueden volver a compartir (0: nada que ofrecer). Lo responde [reshareHost] o [forgetHost].
     */
    val hostReshare: StateFlow<Int> = _hostReshare.asStateFlow()

    private val _missing = MutableStateFlow<List<String>>(emptyList())

    /** Archivos del historial que ya no existen (se avisa una vez y se olvidan). */
    val missing: StateFlow<List<String>> = _missing.asStateFlow()

    /** Huella de la Wi-Fi del servidor propio (solo en la de un router), para el historial. */
    @Volatile
    private var hostNet: String? = null

    /** Los archivos del dueño con permiso permanente que hay ahora en su biblioteca. */
    @Volatile
    private var hostFiles: List<Pair<String, String>> = emptyList()

    fun reportMissing(names: List<String>) {
        if (names.isNotEmpty()) _missing.value = _missing.value + names
    }

    fun clearMissing() {
        _missing.value = emptyList()
    }

    /** «Sí» al aviso: vuelve a compartir lo de antes en esta red; los que faltan se avisan. */
    fun reshareHost() {
        _hostReshare.value = 0
        val net = hostNet ?: return
        appScope.launch(Dispatchers.IO) {
            val shown = session.items.value.mapNotNull { (it.file as? ContentUriFile)?.uri?.toString() }.toSet()
            val stored = history.load().filter { it.host && it.net == net && it.uri !in shown }.distinctBy { it.uri }
            val (alive, gone) = stored.partition { history.readable(contentResolver, it.uri) }
            history.remove { e -> e.host && gone.any { it.uri == e.uri } }
            val files = alive.mapNotNull { e ->
                runCatching { ContentUriFile.from(contentResolver, Uri.parse(e.uri)) }.getOrNull()
                    ?.also { persisted.add(it.uri) }
            }
            if (files.isNotEmpty()) session.addFiles(files)
            reportMissing(gone.map { it.name })
        }
    }

    /** «No» al aviso: no volver a ofrecer lo de antes en esta red. */
    fun forgetHost() {
        _hostReshare.value = 0
        val net = hostNet ?: return
        appScope.launch(Dispatchers.IO) { history.remove { it.host && it.net == net } }
    }

    /** Al arrancar un servidor en la Wi-Fi de un router: se apunta su red y se mira el historial. */
    private suspend fun onHosting() = withContext(Dispatchers.IO) {
        val net = history.currentNetwork()
        hostNet = net
        if (net == null) return@withContext
        val count = history.load().filter { it.host && it.net == net }.distinctBy { it.uri }.size
        _hostReshare.value = count
    }

    /** Al parar: lo que el dueño compartía queda en el historial de esa red (con su permiso). */
    private fun rememberHosting() {
        val net = hostNet ?: return
        hostNet = null
        _hostReshare.value = 0
        val files = hostFiles
        hostFiles = emptyList()
        val keep = files.map { it.first }.toSet()
        history.update { before ->
            val ids = before.filter { it.host && it.net == net }.associate { it.uri to it.fileId }
            before.filter { !(it.host && it.net == net) } +
                files.map { (uri, name) ->
                    SharedHistory.Entry(net, "", "", ids[uri] ?: uri.hashCode().toString(), uri, name, host = true)
                }
        }
        keep.forEach { persisted.remove(Uri.parse(it)) }
    }

    private val _local = MutableStateFlow<LocalLookup>(LocalLookup.Searching)

    /** Servidor de la Wi-Fi actual, si lo hay. Lo refresca [lookForLocalServer]. */
    val local: StateFlow<LocalLookup> = _local.asStateFlow()
    private var lookup: Job? = null

    private val _diagnosis = MutableStateFlow<SignalDiagnosis?>(null)

    /** Último «Diagnosticar señal» (v2); null si aún no se ha hecho. */
    val diagnosis: StateFlow<SignalDiagnosis?> = _diagnosis.asStateFlow()
    private val _diagnosing = MutableStateFlow(false)
    val diagnosing: StateFlow<Boolean> = _diagnosing.asStateFlow()

    /** Mide la señal y, si hay permiso de ubicación, busca una antena mejor de la misma red. */
    fun diagnoseSignal() {
        if (_diagnosing.value) return
        _diagnosing.value = true
        appScope.launch {
            try {
                val signal = WifiSignal.current(this@SendoApplication)
                val antenna = when {
                    signal == null -> AntennaCheck.Idle

                    !WifiSignal.canScan(this@SendoApplication) -> AntennaCheck.NoPermission

                    else -> WifiSignal.betterAntenna(this@SendoApplication)?.let { AntennaCheck.Better(it) }
                        ?: AntennaCheck.Best
                }
                _diagnosis.value = SignalDiagnosis(signal, antenna, WifiSignal.details(this@SendoApplication))
            } finally {
                _diagnosing.value = false
            }
        }
    }

    /** Conexión a la Wi-Fi de un QR (Android 10+). */
    val wifiJoiner by lazy { WifiJoiner(this) }

    private val _shared = MutableStateFlow<SharedOffer?>(null)
    val shared: StateFlow<SharedOffer?> = _shared.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        listenToWifiChanges()
        appScope.launch {
            runCatching { networkStore.settings.first() }.onSuccess { _network.value = it }
            // Se guarda al dejar de escribir un momento, no en cada tecla.
            _network.drop(1).collectLatest {
                delay(SAVE_DELAY_MILLIS)
                runCatching { networkStore.save(it) }
            }
        }
        appScope.launch {
            val loaded = runCatching { profileStore.profile.first() }.getOrDefault(Profile())
            _profile.value = loaded
            // Lo guardado vale desde el principio (antes, «permitir visitantes» no llegaba a la
            // sesión hasta que se tocaba el ajuste).
            applyProfile(loaded)
            _profile.drop(1).collectLatest { value ->
                if (value == null) return@collectLatest
                applyProfile(value)
                delay(SAVE_DELAY_MILLIS)
                runCatching { profileStore.save(value) }
            }
        }
        // Si el sistema mató la app a mitad de una sesión, no quedan subidas huérfanas ni permisos.
        appScope.launch(Dispatchers.IO) {
            uploadDir.listFiles()?.forEach { it.deleteRecursively() }
            // Menos lo compartido por referencia, que se puede volver a compartir (v2).
            val kept = history.keptUris()
            contentResolver.persistedUriPermissions.filter { it.uri !in kept }.forEach { release(it.uri) }
        }
        // Al terminar la sesión se devuelven los permisos de lectura de los archivos del dueño.
        appScope.launch {
            session.state.distinctUntilChangedBy { it.isActive }.collect {
                if (!it.isActive) {
                    withContext(Dispatchers.IO) { rememberHosting() }
                    releaseAll()
                }
            }
        }
        // v2, fase 4: el historial solo vale en la Wi-Fi de un router (la red propia desaparece).
        appScope.launch {
            session.state.map { (it as? SessionState.Sharing)?.net?.mode == NetMode.SAME_WIFI }
                .distinctUntilChanged()
                .collect { if (it) onHosting() }
        }
        appScope.launch {
            session.items.collect { items ->
                hostFiles = items.filter { it.owner == Owner.Host }.mapNotNull { item ->
                    val uri = (item.file as? ContentUriFile)?.uri?.takeIf { it in persisted } ?: return@mapNotNull null
                    uri.toString() to item.file.name
                }
            }
        }
    }

    /**
     * Pide a Android que mantenga el permiso de lectura de lo elegido con el selector. Sin esto,
     * el permiso temporal puede caducar mientras se comparte y la descarga falla con
     * «Permission Denial». Lo que llega por «Compartir» no lo admite y se ignora en silencio.
     */
    fun keepAccess(uris: List<Uri>) {
        uris.forEach { uri ->
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                persisted.add(uri)
            }
        }
    }

    /** Quita un archivo de la biblioteca y, si nadie más lo usa, devuelve su permiso. */
    fun removeItem(item: LibraryItem) {
        session.remove(item.id)
        val uri = (item.file as? ContentUriFile)?.uri ?: return
        if (session.items.value.none { (it.file as? ContentUriFile)?.uri == uri }) release(uri)
    }

    private fun releaseAll() = persisted.toList().forEach(::release)

    private fun release(uri: Uri) {
        runCatching { contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        persisted.remove(uri)
    }

    fun setNetwork(value: NetworkSettings) {
        _network.value = value
    }

    fun setProfile(value: Profile) {
        _profile.value = value
    }

    fun offerShared(offer: SharedOffer?) {
        _shared.value = offer
    }

    /** «Compartir» desde otra app: si ya hay sesión, se añaden; si no, quedan a la espera. */
    fun receiveShared(files: List<ServedFile>) {
        if (files.isEmpty()) return
        if (session.state.value.isActive && session.addFiles(files)) return
        _shared.value = SharedOffer(files)
    }

    private fun applyProfile(value: Profile) {
        session.setServerName(value.serverName)
        session.setAllowRooms(value.allowRooms)
        session.station = value.station
        session.setAllowVisitors(value.allowVisitors)
    }

    /** Arranca el servidor (primero) y el servicio en primer plano; luego se añaden archivos. */
    fun startSharing(files: List<ServedFile>, mode: SendMode) {
        _shared.value = null
        val profile = _profile.value ?: Profile()
        val chat =
            ChatOptions(hostNick = profile.nick, serverName = profile.serverName, allowRooms = profile.allowRooms)
        session.station = profile.station
        session.start(files, sources(mode), chat = chat)
        runCatching { ContextCompat.startForegroundService(this, Intent(this, TransferService::class.java)) }
    }

    /**
     * Mientras se está de visita en [link], la app se apunta para el relevo (R7-12). Termina con el
     * relevo que hay que tomar, o con null si ese servidor no lo admite. Se cancela al salir.
     */
    suspend fun followRelay(link: String): Takeover? {
        if (session.state.value.isActive) return null
        val nick = _profile.value?.nick?.takeIf { it.isNotBlank() } ?: return null
        return withContext(Dispatchers.IO) { RelayFollower(link, nick).run() }
    }

    /** Toma el relevo: servidor en la Wi-Fi actual con el mismo token y la copia del chat. */
    fun takeOver(takeover: Takeover) {
        val profile = _profile.value ?: Profile()
        val chat = ChatOptions(
            hostNick = profile.nick,
            serverName = takeover.name.ifBlank { profile.serverName },
            allowRooms = true,
            restore = takeover.snapshot,
        )
        session.station = profile.station
        session.start(emptyList(), sources(SendMode.SAME_WIFI), chat = chat, takeover = takeover)
        runCatching { ContextCompat.startForegroundService(this, Intent(this, TransferService::class.java)) }
    }

    /** Tras ceder el sitio, el enlace del nuevo servidor en cuanto responda (unos segundos como mucho). */
    suspend fun handoffLink(handoff: Handoff): String? = withContext(Dispatchers.IO) {
        repeat(HANDOFF_TRIES) {
            SendoBeacon.probe(handoff.ip, handoff.token)?.let { return@withContext it.link }
            delay(HANDOFF_STEP_MILLIS)
        }
        null
    }

    /**
     * Servidor Sendo que ya haya en la Wi-Fi actual (R7-05, R7-06; más rápido en la v2). A la vez:
     * el anuncio mDNS y las preguntas directas a la red, empezando por las pistas (el último
     * servidor visto, la puerta de enlace y el servidor DHCP: en la red de un móvil, él mismo). Gana
     * el primero que conteste; como en cada Wi-Fi solo hay uno, no se espera a los demás.
     */
    suspend fun existingServer(): FoundServer? = coroutineScope {
        val self = wifiAddress()
        val winner = CompletableDeferred<FoundServer?>()
        val mdns = launch {
            discovery.browse().collect { list ->
                list.sortedBy { it.since }.firstOrNull { SendoBeacon.answers(it.link) }?.let(winner::complete)
            }
        }
        val probe = launch {
            val found = self?.let { runCatching { SubnetProbe().first(it, probeHints()) }.getOrNull() }
            if (found != null) {
                winner.complete(found)
            } else {
                // Nadie contestó a las preguntas: un poco más de margen para el anuncio mDNS.
                delay(MDNS_GRACE_MILLIS)
                winner.complete(null)
            }
        }
        val found = withTimeoutOrNull(LOOKUP_TIMEOUT_MILLIS) { winner.await() }
        mdns.cancel()
        probe.cancel()
        found?.let { server ->
            runCatching { URI(server.link).host }.getOrNull()?.let { host ->
                launch { runCatching { networkStore.saveLastServerHost(host) } }
            }
        }
        found
    }

    /** Direcciones que preguntar antes que el resto de la red. */
    private suspend fun probeHints(): List<String> {
        val last = runCatching { networkStore.lastServerHost.first() }.getOrDefault("")
        return (listOf(last) + WifiHints.gateways(this)).filter { it.isNotEmpty() }.distinct()
    }

    /**
     * Vuelve a mirar si hay un servidor en la Wi-Fi actual, en segundo plano (v2, fase 1). Mientras
     * este móvil sirve no se busca: el servidor de la red es él.
     */
    fun lookForLocalServer() {
        lookup?.cancel()
        if (session.state.value.isActive) return
        // v2: el último resultado se queda mientras se busca de nuevo (sin parpadeos en Unirse).
        _searching.value = true
        lookup = appScope.launch {
            try {
                val found = runCatching { existingServer() }.getOrNull()
                _local.value = if (found != null) LocalLookup.Found(found) else LocalLookup.None(wifiAddress() != null)
            } finally {
                _searching.value = false
            }
        }
    }

    private val _searching = MutableStateFlow(false)

    /** Hay una búsqueda en marcha (el resultado de [local] puede ser de antes). */
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    /** Pantallas de entrada a la vista (registro, Unirse / Crear): solo entonces se vigila la red. */
    @Volatile
    private var watching = false
    private var networkDebounce: Job? = null

    /**
     * Mientras se ven las pantallas de entrada (v2): escucha sin parar los anuncios mDNS (un
     * servidor recién creado aparece solo) y repite la búsqueda completa cada poco, por si mDNS no
     * pasa. Termina al salir de esas pantallas (se cancela la corrutina).
     */
    suspend fun watchForServers(): Unit = coroutineScope {
        watching = true
        try {
            lookForLocalServer()
            launch {
                discovery.browse().collect { list ->
                    if (session.state.value.isActive) return@collect
                    val current = (_local.value as? LocalLookup.Found)?.server
                    val fresh = list.sortedBy {
                        it.since
                    }.firstOrNull { it.link != current?.link && SendoBeacon.answers(it.link) }
                    if (current == null && fresh != null) _local.value = LocalLookup.Found(fresh)
                    // El que teníamos ya no se anuncia: se comprueba de verdad.
                    if (current != null && list.none { it.link == current.link }) lookForLocalServer()
                }
            }
            while (true) {
                delay(WATCH_EVERY_MILLIS)
                if (!_searching.value) lookForLocalServer()
            }
        } finally {
            watching = false
        }
    }

    /** La app vuelve a primer plano: si se ven las pantallas de entrada, se mira la red otra vez. */
    fun onForeground() {
        if (watching) lookForLocalServer()
    }

    /**
     * Avisos de Android al conectarse, desconectarse o cambiar de Wi-Fi (v2). Se escuchan todas las
     * Wi-Fi, también las que no tienen internet (la de un móvil no lo tiene).
     */
    private fun listenToWifiChanges() {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = wifiChanged()

            override fun onLost(network: Network) = wifiChanged()

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = wifiChanged()
        }
        runCatching { connectivity.registerNetworkCallback(request, callback) }
    }

    private fun wifiChanged() {
        networkDebounce?.cancel()
        networkDebounce = appScope.launch {
            // Al conectarse llegan varios avisos seguidos y la IP tarda un momento: se espera un poco.
            delay(NETWORK_SETTLE_MILLIS)
            if (watching) lookForLocalServer()
        }
    }

    /**
     * Se conecta a la Wi-Fi del QR y busca su servidor (v2, fase 1). Devuelve el enlace, o null
     * si el usuario no aceptó la red, no se pudo conectar o allí no hay ningún Sendo.
     */
    suspend fun joinWifi(wifi: JoinTarget.Wifi): String? {
        wifiJoiner.join(wifi) ?: return null
        repeat(WIFI_FIND_TRIES) {
            existingServer()?.let { return it.link }
            delay(WIFI_FIND_STEP_MILLIS)
        }
        return null
    }

    private fun wifiAddress() = InterfaceResolver.pick(
        InterfaceResolver.systemCandidates().filter { it.name in InterfaceResolver.WIFI_NAMES },
        InterfaceResolver.WIFI_NAMES,
    )

    /** Recurso automático (S7-03): primero la red propia y, si falla, la Wi-Fi actual. */
    private fun sources(mode: SendMode): List<NetworkSource> = when (mode) {
        SendMode.OWN_NETWORK -> listOf(ownNetwork, sameWifi)
        SendMode.SAME_WIFI -> listOf(sameWifi)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            TransferService.CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private companion object {
        const val SAVE_DELAY_MILLIS = 400L
        const val MDNS_GRACE_MILLIS = 1_500L
        const val LOOKUP_TIMEOUT_MILLIS = 6_000L
        const val HANDOFF_TRIES = 20
        const val HANDOFF_STEP_MILLIS = 500L
        const val NEARBY_REFRESH_MILLIS = 30_000L
        const val WIFI_FIND_TRIES = 2
        const val WATCH_EVERY_MILLIS = 20_000L
        const val NETWORK_SETTLE_MILLIS = 1_200L
        const val WIFI_FIND_STEP_MILLIS = 1_500L
    }
}
