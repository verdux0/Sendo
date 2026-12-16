package io.github.verdux0.sendo

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import io.github.verdux0.sendo.core.chat.Names
import io.github.verdux0.sendo.core.data.NetworkSettings
import io.github.verdux0.sendo.core.data.Profile
import io.github.verdux0.sendo.core.network.FoundServer
import io.github.verdux0.sendo.core.network.LocalOnlyHotspotSource
import io.github.verdux0.sendo.core.network.NetMode
import io.github.verdux0.sendo.core.qr.JoinTarget
import io.github.verdux0.sendo.core.server.LibraryItem
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.session.EndReason
import io.github.verdux0.sendo.core.session.SendSession
import io.github.verdux0.sendo.core.session.SessionState
import io.github.verdux0.sendo.core.session.isActive
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Nickname y color para la página del chat, en el fragmento (#…): nunca viajan por la red así. */
private fun chatFragment(profile: Profile?): String {
    val nick = profile?.nick.orEmpty()
    val color = Names.cleanColor(profile?.color).orEmpty()
    val text = "&texto=" + (profile?.textSize ?: 1)
    // app=1: la página esconde su nickname y su rueda; en la app van en la barra de arriba.
    return "nick=" + Uri.encode(nick) + (if (color.isEmpty()) "" else "&color=" + Uri.encode(color)) + text + "&app=1"
}

private fun Context.cameraGranted(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun nickColor(profile: Profile): Color {
    val hex = Names.cleanColor(profile.color) ?: Names.defaultColor(profile.nick)
    return Color(android.graphics.Color.parseColor(hex))
}

/** Dónde compartir lo que se elija: la página del servidor, la sala y el pase del chat. */
private data class SharingTarget(val page: String, val room: String, val pass: String?)

/** Pantalla de debajo del chat: el inicio o el montaje del servidor. */
private enum class Screen { HOME, JOIN, SERVER }

/** Lo que llena la pantalla. El orden da la dirección: ir a uno de más abajo es ir «hacia dentro». */
private enum class Dest { NICK, HOME, JOIN, SEND, SETTINGS, CHAT }

/** Destino que se ve y, en el chat, su enlace (el que se va lo conserva durante el fundido). */
private data class Shown(val dest: Dest, val chat: String? = null)

class MainActivity : ComponentActivity() {
    private val app: SendoApplication get() = application as SendoApplication
    private val session: SendSession get() = app.session

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            SendoTheme {
                val profile by app.profile.collectAsState()
                ScaledText(profile?.textSize ?: 1) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        AppRoute()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // v2: al volver (quizá tras cambiar de Wi-Fi en Ajustes de Android) se mira la red otra vez.
        app.onForeground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    /** «Compartir» desde otra app (S6-02), uno o varios archivos. */
    private fun handleShare(intent: Intent?) {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND ->
                listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))

            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()

            else -> emptyList()
        }
        if (uris.isEmpty()) return
        lifecycleScope.launch {
            app.receiveShared(readFiles(uris))
        }
    }

    /** Lee nombre, tamaño y tipo, y comprueba que se puede abrir: lo ilegible no se publica. */
    private suspend fun readFiles(uris: List<Uri>): List<ServedFile> = withContext(Dispatchers.IO) {
        app.fileAccess.open(uris)
    }

    /** Guarda una copia de un archivo subido por un visitante donde elija el host. */
    private suspend fun export(item: LibraryItem, target: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            contentResolver.openOutputStream(target)?.use { out ->
                item.file.openAt(0).use { it.copyTo(out) }
            } ?: error("No se puede escribir")
        }.isSuccess
    }

    /**
     * Orden de la app (C5-14): primero el pase (nickname), luego el índice de salas y bibliotecas
     * y, al pulsar «Crear», el montaje del servidor de siempre. El chat se abre encima de todo.
     */
    @Composable
    private fun AppRoute() {
        val profile by app.profile.collectAsState()
        val state by session.state.collectAsState()
        val offer by app.shared.collectAsState()
        val scope = rememberCoroutineScope()
        var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
        var editingNick by rememberSaveable { mutableStateOf(false) }
        // Salas de otro servidor: el enlace y, aparte, la sala o invitación; el pase se añade al abrir.
        var chatUrl by rememberSaveable { mutableStateOf<String?>(null) }
        var showVisitorQr by rememberSaveable { mutableStateOf(false) }
        val refsActive by app.references.active.collectAsState()
        // v2: «Subir archivos» del visitante dentro de la app: por referencia, sin subirlos.
        var sharingTo by remember { mutableStateOf<SharingTarget?>(null) }
        val shareRefs = rememberLauncherForActivityResult(PickFiles()) { uris ->
            val target = sharingTo
            sharingTo = null
            if (target != null && uris.isNotEmpty()) app.references.share(target.page, target.room, uris, target.pass)
        }
        // «Cámara» del chat: la foto se comparte por referencia igual que una elegida en el selector.
        val visitorPhoto = rememberCameraShot { uri ->
            val target = sharingTo
            sharingTo = null
            if (target != null) app.references.share(target.page, target.room, listOf(uri), target.pass)
        }
        var chatExtra by rememberSaveable { mutableStateOf("") }
        var problem by remember { mutableStateOf<JoinProblem?>(null) }
        val local by app.local.collectAsState()
        val searching by app.searching.collectAsState()
        // Servidores de esta Wi-Fi por los que ya se ha preguntado: no se repite la pregunta.
        var asked by rememberSaveable { mutableStateOf(emptyList<String>()) }
        // Se dijo «No» al servidor de la red: Unirse / Crear en modo «fuera».
        var outside by rememberSaveable { mutableStateOf(false) }
        // «Unirse con QR a otra red»: el lector aunque aquí haya servidor.
        var qrOnly by rememberSaveable { mutableStateOf(false) }
        var joiningWifi by remember { mutableStateOf<String?>(null) }
        val bridge = remember { BridgeCaps.of(this) }
        val diagnosis by app.diagnosis.collectAsState()
        val diagnosing by app.diagnosing.collectAsState()
        // Sin permiso de ubicación se mide igual la señal; solo falta la búsqueda de antenas.
        val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            app.diagnoseSignal()
        }
        val diagnostics: @Composable ColumnScope.() -> Unit = {
            DiagnosticsContent(diagnosis, diagnosing, bridge, onDiagnose = {
                if (WifiSignal.canScan(this@MainActivity)) {
                    app.diagnoseSignal()
                } else {
                    askLocation.launch(WifiSignal.locationPermissions())
                }
            })
        }
        fun openRooms(link: String, extra: String = "") {
            chatExtra = extra
            chatUrl = link
        }

        fun closeRooms() {
            chatUrl = null
            app.leaveVisit()
        }

        fun joinWifi(wifi: JoinTarget.Wifi) {
            joiningWifi = wifi.ssid
            scope.launch {
                val link = app.joinWifi(wifi)
                joiningWifi = null
                if (link != null) {
                    qrOnly = false
                    openRooms(link)
                } else {
                    app.wifiJoiner.leave()
                    problem = JoinProblem.NoServerThere(wifi.ssid)
                }
            }
        }

        /** v2, fase 5a: visitar un servidor cercano es entrar en su Wi-Fi (se deja la de ahora). */
        fun visit(server: NearbyServer) {
            val wifi = server.wifi() ?: return
            if (chatUrl != null) closeRooms()
            editingNick = false
            qrOnly = false
            screen = Screen.JOIN
            joinWifi(wifi)
        }

        val nearbyList: @Composable ColumnScope.() -> Unit = {
            NearbyContent(app.nearbySupported, app::nearbyServers, ::visit)
        }

        fun join(text: String?) {
            problem = when (val target = text?.let(JoinTarget::parse)) {
                null -> JoinProblem.NoQrFound

                is JoinTarget.Link -> {
                    val room = target.room?.let { "&sala=" + Uri.encode(it) }.orEmpty()
                    val invite = target.invite?.let { "&inv=" + Uri.encode(it) }.orEmpty()
                    app.rememberServer(target.url)
                    openRooms(target.url, room + invite)
                    null
                }

                is JoinTarget.Wifi -> if (app.wifiJoiner.supported) {
                    joinWifi(target)
                    null
                } else {
                    JoinProblem.WifiFirst(target.ssid)
                }

                JoinTarget.Unknown -> JoinProblem.NotSendo
            }
        }

        val photoFile = remember { File(File(cacheDir, "qr").apply { mkdirs() }, "foto.jpg") }
        val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            if (ok) scope.launch { join(QrPhoto.read(contentResolver, Uri.fromFile(photoFile))) }
        }
        val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) scope.launch { join(QrPhoto.read(contentResolver, uri)) }
        }

        // 1.4: escáner en vivo. Sin permiso de cámara (o si falla), la foto con la cámara del sistema.
        var scanning by rememberSaveable { mutableStateOf(false) }
        fun photoInstead() {
            val target = FileProvider.getUriForFile(this, "$packageName.archivos", photoFile)
            runCatching { takePhoto.launch(target) }.onFailure { problem = JoinProblem.NoCamera }
        }
        val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) scanning = true else photoInstead()
        }
        if (scanning) {
            LiveQrScanner(
                title = getString(R.string.join_scan),
                onResult = {
                    scanning = false
                    join(it)
                },
                onFallback = {
                    scanning = false
                    photoInstead()
                },
                onClose = { scanning = false },
            )
        }

        // Al arrancar una sesión se pasa a su pantalla; al cerrarse, el chat del anfitrión se cierra.
        LaunchedEffect(state.isActive) {
            if (state.isActive) screen = Screen.SERVER
        }
        // R7-07: si este servidor cedió ante otro más antiguo de la red del local, se entra en ese.
        LaunchedEffect(state) {
            val to = (state as? SessionState.Finished)?.takeIf { it.reason == EndReason.YIELDED }?.yieldedTo
            if (to != null) {
                app.stopSession().join()
                screen = Screen.HOME
                openRooms(to)
                Toast.makeText(this@MainActivity, R.string.local_yielded, Toast.LENGTH_LONG).show()
            }
        }
        // Al detener el servidor se vuelve al inicio (Unirse / Crear), no al paso 1 de crear.
        var wasSharing by remember { mutableStateOf(false) }
        LaunchedEffect(state) {
            if (state is SessionState.Sharing) {
                wasSharing = true
            } else if (state == SessionState.Idle && wasSharing) {
                wasSharing = false
                screen = Screen.HOME
                app.lookForLocalServer()
                // R7-12: si otro móvil tomó el relevo, se entra en su servidor como uno más.
                val handoff = session.handoff.value
                if (handoff != null) {
                    val link = app.handoffLink(handoff)
                    if (link != null) openRooms(link, handoff.passKey?.let { "&pase=" + Uri.encode(it) }.orEmpty())
                }
            }
        }
        // v2, fase 4: historial. Lo que el host compartía antes en esta Wi-Fi y lo que ya no existe.
        val hostReshare by app.hostReshare.collectAsState()
        if (hostReshare > 0 && state is SessionState.Sharing) {
            ConfirmDialog(
                title = getString(R.string.history_title),
                text = resources.getQuantityString(R.plurals.history_host_text, hostReshare, hostReshare),
                onYes = app::reshareHost,
                onNo = app::forgetHost,
            )
        }
        val missing by app.missing.collectAsState()
        if (missing.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = app::clearMissing,
                title = { Text(stringResource(R.string.history_missing_title)) },
                text = { Text(missing.joinToString("\n")) },
                confirmButton = { TextButton(onClick = app::clearMissing) { Text(stringResource(R.string.ok)) } },
            )
        }
        BackHandler(enabled = editingNick) { editingNick = false }
        BackHandler(enabled = screen == Screen.SERVER && state == SessionState.Idle && offer == null) {
            screen = Screen.HOME
        }
        BackHandler(enabled = screen == Screen.JOIN && !editingNick && chatUrl == null) { screen = Screen.HOME }
        // Enlaces de los servidores de este móvil: nunca se abren como «otro servidor de la red».
        var ownLinks by rememberSaveable { mutableStateOf(emptyList<String>()) }
        LaunchedEffect(state) {
            val own = (state as? SessionState.Sharing)?.linkQr ?: return@LaunchedEffect
            if (own !in ownLinks) ownLinks = ownLinks + own
        }

        // v2: mientras se ven las pantallas de entrada (registro, Unirse / Crear) se vigila la red:
        // un servidor recién creado aparece solo y un cambio de Wi-Fi se nota sin reiniciar la app.
        if (state == SessionState.Idle && chatUrl == null) {
            LaunchedEffect(Unit) { app.watchForServers() }
        }
        val current = profile ?: return
        val openChat = chatUrl
        val homeActions = HomeActions(
            onScanQr = {
                problem = null
                if (cameraGranted()) scanning = true else askCamera.launch(Manifest.permission.CAMERA)
            },
            onPickQrPhoto = {
                problem = null
                pickPhoto.launch("image/*")
            },
            onJoinText = ::join,
            onOpenWifiSettings = { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
            onChangeNick = { editingNick = true },
            onJoin = {
                problem = null
                qrOnly = false
                screen = Screen.JOIN
                // Siempre una búsqueda nueva antes de decir que aquí no hay servidor.
                app.lookForLocalServer()
            },
            onBack = { screen = Screen.HOME },
            onCreate = { screen = Screen.SERVER },
            onCreateOwn = { screen = Screen.SERVER },
            onJoinOther = {
                problem = null
                qrOnly = true
                screen = Screen.JOIN
            },
            onStayOutside = { outside = false },
            onOpenPeer = { link -> openRooms(link) },
        )
        // v2, fase 1: al terminar el registro, si hay servidor en esta Wi-Fi se pregunta si entrar.
        val offered = (local as? LocalLookup.Found)?.server
        if (current.nick.isNotEmpty() && offered != null && offered.link !in asked && offered.link !in ownLinks &&
            openChat == null && state == SessionState.Idle && screen == Screen.HOME && !editingNick
        ) {
            ConfirmDialog(
                title = getString(R.string.join_ask_title, offered.name),
                text = getString(R.string.join_ask_text),
                onYes = {
                    asked = asked + offered.link
                    outside = false
                    openRooms(offered.link)
                },
                onNo = {
                    asked = asked + offered.link
                    outside = true
                },
            )
        }
        if (current.nick.isNotEmpty() && openChat != null) {
            // Fuera de la animación: lo que hace el chat de visita (relevo, diálogos) empieza y
            // acaba con él, no con su fundido.
            // R7-12: mientras se está de visita, la app se apunta para tomar el relevo.
            LaunchedEffect(openChat) {
                val takeover = app.followRelay(openChat) ?: return@LaunchedEffect
                app.startSession(emptyList(), SendMode.SAME_WIFI, takeover)
                // Ya no se está de visita: lo compartido allí por referencia se acaba (el
                // servidor ahora es este móvil). La Wi-Fi se queda: el servidor nuevo va por ella.
                app.references.stop()
                chatUrl = null
                Toast.makeText(this@MainActivity, R.string.relay_taken, Toast.LENGTH_LONG).show()
            }
            // v2: lo que se compartía aquí por referencia y ahora no (la app se cerró o se salió).
            var reshareOffer by remember(openChat) { mutableIntStateOf(0) }
            LaunchedEffect(openChat) {
                reshareOffer = withContext(Dispatchers.IO) { app.references.pendingFor(openChat) }
            }
            if (reshareOffer > 0) {
                ConfirmDialog(
                    title = getString(R.string.refs_reshare_title),
                    text = resources.getQuantityString(R.plurals.refs_reshare_text, reshareOffer, reshareOffer),
                    onYes = {
                        reshareOffer = 0
                        app.references.reshare(openChat, app::reportMissing)
                    },
                    onNo = { reshareOffer = 0 },
                )
            }
            if (showVisitorQr) {
                VisitorQrDialog(link = openChat.substringBefore('#'), onClose = { showVisitorQr = false })
            }
            if (editingNick) {
                SettingsDialog(
                    profile = current,
                    // Con niveles, guardar no cierra Ajustes: se sale con «Cerrar» o atrás.
                    onSave = { app.setProfile(it) },
                    onClose = { editingNick = false },
                    server = null,
                    diagnostics = diagnostics,
                    shared = refsActive?.let { active ->
                        { SharedRefsContent(active, onStop = { app.references.stop() }) }
                    },
                    nearby = nearbyList,
                    // De visita, el enlace por el que se entró (sin el pase del fragmento).
                    links = openChat.substringBefore('#').let { link ->
                        listOf(LinkItem(getString(R.string.link_main), link, link, link))
                    },
                )
            }
        }
        val shown = when {
            current.nick.isEmpty() -> Shown(Dest.NICK)
            openChat != null -> Shown(Dest.CHAT, openChat)
            editingNick && screen != Screen.SERVER -> Shown(Dest.SETTINGS)
            screen == Screen.HOME && offer == null && state == SessionState.Idle -> Shown(Dest.HOME)
            screen == Screen.JOIN && offer == null && state == SessionState.Idle -> Shown(Dest.JOIN)
            else -> Shown(Dest.SEND)
        }
        // Cambio de pantalla con fundido. La clave es solo el destino: si cambia el enlace del chat,
        // el mismo WebView carga el nuevo (no se recrea ni se anima).
        AnimatedContent(
            targetState = shown,
            contentKey = { it.dest },
            transitionSpec = { screenChange(forward = targetState.dest >= initialState.dest) },
            label = "pantalla",
        ) { now ->
            BackOnlyWhileShown(this@MainActivity.lifecycle) {
                when (now.dest) {
                    Dest.NICK -> NickScreen(
                        initial = current.nick,
                        initialColor = current.color,
                        onSave = { nick, color -> app.setProfile(current.copy(nick = nick, color = color)) },
                    )

                    // Salas de otro servidor (visitante): barra de la app con volver y ⚙.
                    Dest.CHAT -> ChatWebScreen(
                        url = now.chat.orEmpty() + "#" + chatFragment(current) + chatExtra,
                        onClose = ::closeRooms,
                        onShareFiles = { page, room, pass, kind ->
                            sharingTo = SharingTarget(page, room, pass)
                            if (kind == ShareKind.CAMERA) {
                                visitorPhoto()
                            } else {
                                runCatching { shareRefs.launch(kind.mimes) }
                            }
                        },
                        onLoadFailed = {
                            // Solo el chat que se ve: el que se está yendo ya no cierra nada.
                            if (chatUrl != null && chatUrl == now.chat) {
                                closeRooms()
                                Toast.makeText(this@MainActivity, R.string.join_unreachable, Toast.LENGTH_LONG).show()
                            }
                        },
                        title = getString(R.string.app_name),
                    ) {
                        // También el visitante puede enseñar el QR para que otro entre.
                        QrButton(onClick = { showVisitorQr = true })
                        GearButton(onClick = { editingNick = true })
                    }

                    Dest.SETTINGS -> SettingsScreen(
                        profile = current,
                        onSave = { app.setProfile(it) },
                        onClose = { editingNick = false },
                        server = null,
                        diagnostics = diagnostics,
                    )

                    Dest.HOME -> HomeScreen(
                        nick = current.nick,
                        nickColor = nickColor(current),
                        local = local,
                        outside = outside,
                        version = BuildConfigInfo.versionName(this@MainActivity),
                        actions = homeActions,
                    )

                    Dest.JOIN -> JoinScreen(
                        localServer = if (qrOnly) null else (local as? LocalLookup.Found)?.server,
                        searching = !qrOnly && searching,
                        joiningWifi = joiningWifi,
                        problem = problem,
                        actions = homeActions,
                        nearby = nearbyList.takeIf { joiningWifi == null },
                    )

                    Dest.SEND -> SendRoute(
                        profile = current,
                        // El último resultado manda (sin parpadeos en cada búsqueda periódica); antes de
                        // crear en la red actual se vuelve a comprobar igualmente (R7-05).
                        here = (local as? LocalLookup.None)?.onWifi == true,
                        checking = searching || local == LocalLookup.Searching,
                        onBackHome = { screen = Screen.HOME },
                        onSettings = { editingNick = true },
                        settingsOpen = editingNick,
                        onCloseSettings = { editingNick = false },
                        diagnostics = diagnostics,
                        onEnter = { link ->
                            screen = Screen.HOME
                            openRooms(link)
                        },
                    )
                }
            }
        }
    }

    @Composable
    private fun SendRoute(
        profile: Profile,
        /** Se puede crear en la Wi-Fi actual: hay Wi-Fi y no tiene servidor. */
        here: Boolean,
        /** Se está mirando la red: «En la red actual» aún no se sabe. */
        checking: Boolean,
        onBackHome: () -> Unit,
        onSettings: () -> Unit,
        settingsOpen: Boolean,
        onCloseSettings: () -> Unit,
        diagnostics: @Composable ColumnScope.() -> Unit,
        /** Entrar en el servidor que ya hay en la red del local (R7-05). */
        onEnter: (String) -> Unit,
    ) {
        val state by session.state.collectAsState()
        val items by session.items.collectAsState()
        val uploadsAllowed by session.uploadsAllowed.collectAsState()
        val offer by app.shared.collectAsState()
        val network by app.network.collectAsState()
        val bridge by session.bridgeState.collectAsState()
        val scope = rememberCoroutineScope()
        var pendingMode by rememberSaveable { mutableStateOf(SendMode.OWN_NETWORK) }
        var notice by rememberSaveable { mutableStateOf<Int?>(null) }
        // Archivos con los que arranca la sesión tras pedir permisos (los compartidos o un reintento).
        var pendingFiles by remember { mutableStateOf<List<ServedFile>>(emptyList()) }
        // Si el servidor que arranca tras los permisos reactiva el último parado (v2).
        var pendingResume by rememberSaveable { mutableStateOf(false) }
        val resumable by session.resumable.collectAsState()
        var saving by remember { mutableStateOf<LibraryItem?>(null) }

        var addingToRoom by rememberSaveable { mutableStateOf("") }
        val addFiles = rememberLauncherForActivityResult(PickFiles()) { uris ->
            val room = addingToRoom
            addingToRoom = ""
            if (uris.isNotEmpty()) scope.launch { session.addFiles(readFiles(uris), room) }
        }
        // «Cámara» del chat del anfitrión: la foto entra en la sala como una elegida en el selector.
        val hostPhoto = rememberCameraShot { uri ->
            val room = addingToRoom
            addingToRoom = ""
            scope.launch { session.addFiles(readFiles(listOf(uri)), room) }
        }

        val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            val item = saving
            saving = null
            if (uri != null && item != null) {
                scope.launch { notice = if (export(item, uri)) R.string.saved else R.string.save_failed }
            }
        }

        // Puente entre redes (C5-09): QR por foto, como en «Unirse con QR».
        val bridgePhotoFile = remember { File(File(cacheDir, "qr").apply { mkdirs() }, "puente.jpg") }

        fun joinBridge(text: String?) {
            notice = if (text != null && session.joinBridge(text)) null else R.string.bridge_bad_qr
        }
        val bridgeTakePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            if (ok) scope.launch { joinBridge(QrPhoto.read(contentResolver, Uri.fromFile(bridgePhotoFile))) }
        }
        val bridgePickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) scope.launch { joinBridge(QrPhoto.read(contentResolver, uri)) }
        }
        var bridgeNext by remember { mutableStateOf<BridgeAction?>(null) }
        var bridgeScanning by rememberSaveable { mutableStateOf(false) }

        fun bridgePhotoInstead() {
            val target = FileProvider.getUriForFile(this, "$packageName.archivos", bridgePhotoFile)
            runCatching { bridgeTakePhoto.launch(target) }.onFailure { bridgePickPhoto.launch("image/*") }
        }
        val bridgeAskCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) bridgeScanning = true else bridgePhotoInstead()
        }
        if (bridgeScanning) {
            LiveQrScanner(
                title = getString(R.string.bridge_join),
                onResult = {
                    bridgeScanning = false
                    joinBridge(it)
                },
                onFallback = {
                    bridgeScanning = false
                    bridgePhotoInstead()
                },
                onClose = { bridgeScanning = false },
            )
        }

        fun runBridge(action: BridgeAction) {
            when (action) {
                BridgeAction.HOST -> if (session.startBridgeHost() == null) notice = R.string.bridge_unsupported

                BridgeAction.PHOTO ->
                    if (cameraGranted()) bridgeScanning = true else bridgeAskCamera.launch(Manifest.permission.CAMERA)

                BridgeAction.GALLERY -> bridgePickPhoto.launch("image/*")
            }
        }
        val bridgePermissions = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) { result ->
            val action = bridgeNext
            bridgeNext = null
            if (action != null && result.values.all { it }) runBridge(action) else notice = R.string.bridge_permission
        }

        fun askBridge(action: BridgeAction) {
            notice = null
            val missing = BridgePermissions.missing(this)
            if (missing.isEmpty()) {
                runBridge(action)
            } else {
                bridgeNext = action
                bridgePermissions.launch(missing)
            }
        }

        fun proceed() {
            val files = pendingFiles
            pendingFiles = emptyList()
            val resume = pendingResume
            pendingResume = false
            app.startSession(files, pendingMode, resume = resume)
        }

        val permissions = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) {
            when {
                pendingMode == SendMode.SAME_WIFI -> proceed()

                // Sin permiso para la red propia se comparte igual por la Wi-Fi actual, avisando.
                !HotspotPermissions.hotspotGranted(this) -> {
                    notice = R.string.permission_denied
                    pendingMode = SendMode.SAME_WIFI
                    proceed()
                }

                !HotspotPermissions.locationReady(this) -> notice = R.string.location_off

                else -> proceed()
            }
        }

        // R7-05: en la red del local solo hay un servidor. Antes de crear se mira si ya hay uno.
        var lookingHere by remember { mutableStateOf(false) }
        var existing by remember { mutableStateOf<FoundServer?>(null) }

        fun chooseChecked(mode: SendMode, files: List<ServedFile>, resume: Boolean = pendingResume) {
            notice = null
            pendingMode = mode
            pendingFiles = files
            pendingResume = resume
            val missing = HotspotPermissions.missing(this, mode)
            when {
                missing.isNotEmpty() -> permissions.launch(missing)

                mode == SendMode.OWN_NETWORK && !HotspotPermissions.locationReady(this) ->
                    notice = R.string.location_off

                else -> proceed()
            }
        }

        fun choose(mode: SendMode, files: List<ServedFile>, resume: Boolean = false) {
            pendingResume = resume
            if (mode != SendMode.SAME_WIFI) return chooseChecked(mode, files)
            notice = null
            lookingHere = true
            scope.launch {
                val found = app.existingServer()
                lookingHere = false
                if (found == null) {
                    chooseChecked(mode, files)
                } else {
                    pendingFiles = files
                    existing = found
                }
            }
        }
        if (lookingHere) {
            AlertDialog(
                onDismissRequest = {},
                confirmButton = {},
                text = { Text(stringResource(R.string.local_checking)) },
            )
        }
        existing?.let { found ->
            AlertDialog(
                onDismissRequest = { existing = null },
                title = { Text(stringResource(R.string.local_exists_title)) },
                text = { Text(stringResource(R.string.local_exists_text, found.name)) },
                confirmButton = {
                    Button(onClick = {
                        existing = null
                        pendingFiles = emptyList()
                        onEnter(found.link)
                    }) { Text(stringResource(R.string.local_exists_enter)) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        existing = null
                        chooseChecked(SendMode.OWN_NETWORK, pendingFiles)
                    }) { Text(stringResource(R.string.local_exists_own)) }
                },
            )
        }

        val actions = SendActions(
            onChoose = { mode -> choose(mode, offer?.files.orEmpty()) },
            onRetry = { files, mode -> choose(mode, files) },
            onResume = { mode -> choose(mode, offer?.files.orEmpty(), resume = true) },
            onForgetResume = { session.forgetResumable() },
            onCancelOffer = { app.offerShared(null) },
            onNetworkChange = { app.setNetwork(it) },
            onAddFiles = {
                addingToRoom = ""
                addFiles.launch(arrayOf("*/*"))
            },
            onAddFilesToRoom = { room, kind ->
                addingToRoom = room
                if (kind == ShareKind.CAMERA) hostPhoto() else runCatching { addFiles.launch(kind.mimes) }
            },
            onRemove = { app.removeItem(it) },
            onSave = { item ->
                saving = item
                saveAs.launch(item.file.name)
            },
            onUploadsAllowed = { session.setUploadsAllowed(it) },
            onOpenLocationSettings = { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
            onStop = {
                notice = null
                app.stopSession()
            },
            onProfileChange = { app.setProfile(it) },
            onBackHome = onBackHome,
            onSettings = onSettings,
            onBridge = ::askBridge,
            onBridgeStop = { session.stopBridge() },
            onCheckNetwork = { app.lookForLocalServer() },
        )
        val bridgeUi = BridgeUi(bridge, session.bridgeSupported)
        // Ajustes › Red (v2): nombre y contraseña nuevos para la Wi-Fi propia, y cuántos se caerán.
        var wifiChange by remember { mutableStateOf<Pair<NetworkSettings, Int>?>(null) }

        fun applyWifi(wanted: NetworkSettings) {
            app.setNetwork(wanted)
            scope.launch {
                val ok = session.restartOwnNetwork()
                notice = if (ok) R.string.wifi_changed else R.string.wifi_change_failed
            }
        }
        val sharing = state as? SessionState.Sharing
        val hostUrl = sharing?.hostChatUrl
        val inheritedFrom = sharing?.inheritedFrom
        if (sharing != null && hostUrl != null) {
            // C5-23: con el servidor en marcha, la app ES las salas. Arriba a la derecha: subidas,
            // QR y ajustes (Usuario y Servidor), encima de las salas sin recargarlas.
            // Las salas aparecen con un fundido; al irse desaparecen en el acto (el WebView no se queda).
            FadeInOnce { HostRooms(sharing, items, hostUrl + "&" + chatFragment(profile), profile, actions) }
            if (settingsOpen) {
                SettingsDialog(
                    profile = profile,
                    onSave = { app.setProfile(it) },
                    onClose = onCloseSettings,
                    server = {
                        val owner = inheritedFrom
                        if (owner != null) {
                            // Relevo (v2): este móvil solo sirve; los ajustes son del host.
                            HeirSettings(owner) {
                                onCloseSettings()
                                actions.onStop()
                            }
                        } else {
                            ServerSettings(
                                profile,
                                uploadsAllowed,
                                actions,
                                local = sharing.net.mode == NetMode.SAME_WIFI,
                            ) {
                                onCloseSettings()
                                actions.onStop()
                            }
                        }
                    },
                    diagnostics = diagnostics,
                    network = network@{
                        if (inheritedFrom != null) {
                            HeirNetwork(sharing.knownWifi?.ssid)
                            return@network
                        }
                        ServerNameEditor(profile.serverName) {
                            app.setProfile(profile.copy(serverName = it))
                        }
                        val net = sharing.net
                        val own = net.mode == NetMode.HOTSPOT_LOCAL
                        val running = if (own) {
                            NetworkSettings(net.ssid.orEmpty(), net.passphrase.orEmpty())
                        } else {
                            NetworkSettings(sharing.knownWifi?.ssid.orEmpty(), sharing.knownWifi?.passphrase.orEmpty())
                        }
                        val editing = when {
                            !own -> WifiEditing.ROUTER
                            LocalOnlyHotspotSource.customSupported -> WifiEditing.EDITABLE
                            else -> WifiEditing.SYSTEM_CHOOSES
                        }
                        WifiEditor(running, editing) { wanted ->
                            // Quien esté conectado se cae al rehacer la Wi-Fi: se pregunta antes.
                            val others = session.othersOnline()
                            if (others > 0) wifiChange = wanted to others else applyWifi(wanted)
                        }
                    },
                    // Puente entre redes: solo el host, con chat y si el móvil puede.
                    bridge = if (inheritedFrom == null && sharing.hostChatUrl != null && bridgeUi.supported) {
                        { BridgeSection(bridgeUi.state, actions) }
                    } else {
                        null
                    },
                    links = sharingLinks(sharing),
                )
                wifiChange?.let { (wanted, others) ->
                    ConfirmDialog(
                        title = getString(R.string.wifi_change_title),
                        text = resources.getQuantityString(R.plurals.wifi_change_text, others, others),
                        onYes = {
                            wifiChange = null
                            applyWifi(wanted)
                        },
                        onNo = { wifiChange = null },
                    )
                }
            }
            if (notice != null) {
                LaunchedEffect(notice) {
                    notice?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show() }
                    notice = null
                }
            }
            return
        }
        // Crear ↔ Ajustes: el mismo cambio suave que entre pantallas.
        AnimatedContent(
            targetState = settingsOpen,
            transitionSpec = { screenChange(forward = targetState) },
            label = "ajustes",
        ) { open ->
            if (open) {
                // Ajustes (C5-22): bloque «Usuario» y, con el servidor en marcha, bloque «Servidor».
                SettingsScreen(
                    profile = profile,
                    onSave = { app.setProfile(it) },
                    onClose = onCloseSettings,
                    server = null,
                    diagnostics = diagnostics,
                    // Al crear (v2): el nombre del servidor y la Wi-Fi propia que se creará.
                    network = {
                        ServerNameEditor(profile.serverName) { app.setProfile(profile.copy(serverName = it)) }
                        val editing = if (LocalOnlyHotspotSource.customSupported) {
                            WifiEditing.EDITABLE
                        } else {
                            WifiEditing.SYSTEM_CHOOSES
                        }
                        WifiEditor(network, editing) { app.setNetwork(it) }
                    },
                )
            } else {
                SendScreen(
                    state = state,
                    items = items,
                    offer = offer,
                    network = network,
                    profile = profile,
                    version = BuildConfigInfo.versionName(this@MainActivity),
                    notice = notice,
                    here = here,
                    checking = checking,
                    resumable = resumable,
                    actions = actions,
                )
            }
        }
    }
}
