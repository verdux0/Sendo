package io.github.verdux0.sendo

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.verdux0.sendo.core.chat.ChatHub
import io.github.verdux0.sendo.core.chat.Names
import io.github.verdux0.sendo.core.data.NetworkSettings
import io.github.verdux0.sendo.core.data.Profile
import io.github.verdux0.sendo.core.network.CredentialProblem
import io.github.verdux0.sendo.core.network.HotspotCredentialRules
import io.github.verdux0.sendo.core.network.LocalOnlyHotspotSource
import io.github.verdux0.sendo.core.network.NetError
import io.github.verdux0.sendo.core.network.NetMode
import io.github.verdux0.sendo.core.network.WifiSecurity
import io.github.verdux0.sendo.core.qr.QrMatrix
import io.github.verdux0.sendo.core.server.LibraryItem
import io.github.verdux0.sendo.core.server.Owner
import io.github.verdux0.sendo.core.server.ReceptorPage
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.server.Thumbnails
import io.github.verdux0.sendo.core.session.BridgeState
import io.github.verdux0.sendo.core.session.EndReason
import io.github.verdux0.sendo.core.session.Resume
import io.github.verdux0.sendo.core.session.SessionError
import io.github.verdux0.sendo.core.session.SessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext

/** Lo que la pantalla puede pedir; lo resuelve [MainActivity]. */
class SendActions(
    val onChoose: (SendMode) -> Unit,
    val onRetry: (List<ServedFile>, SendMode) -> Unit,
    /** Reactivar el último servidor parado ([SendSession.resumable]) en la red [SendMode] (v2). */
    val onResume: (SendMode) -> Unit,
    /** Empezar de cero: se olvida el servidor parado. */
    val onForgetResume: () -> Unit,
    val onCancelOffer: () -> Unit,
    val onNetworkChange: (NetworkSettings) -> Unit,
    val onAddFiles: () -> Unit,
    /**
     * «Subir archivos» desde la galería de una sala: el selector (o la cámara, según [ShareKind])
     * y, sin copiarlos, a esa sala (v2).
     */
    val onAddFilesToRoom: (room: String, kind: ShareKind) -> Unit,
    val onRemove: (LibraryItem) -> Unit,
    val onSave: (LibraryItem) -> Unit,
    val onUploadsAllowed: (Boolean) -> Unit,
    val onOpenLocationSettings: () -> Unit,
    val onStop: () -> Unit,
    val onProfileChange: (Profile) -> Unit,
    val onBackHome: () -> Unit,
    val onSettings: () -> Unit,
    val onBridge: (BridgeAction) -> Unit,
    val onBridgeStop: () -> Unit,
    /** Volver a mirar la Wi-Fi actual (al entrar en «¿Dónde crearlo?»). */
    val onCheckNetwork: () -> Unit,
)

/** Qué pide la tarjeta del puente: enseñar el QR, o leer el del otro con foto o de la galería. */
enum class BridgeAction { HOST, PHOTO, GALLERY }

/** Puente entre redes (C5-09) tal como lo enseña la pantalla. */
data class BridgeUi(val state: BridgeState, val supported: Boolean)

@Composable
fun SendScreen(
    state: SessionState,
    items: List<LibraryItem>,
    offer: SharedOffer?,
    network: NetworkSettings,
    profile: Profile,
    version: String,
    notice: Int?,
    here: Boolean,
    checking: Boolean,
    resumable: Resume?,
    actions: SendActions,
) {
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CornerSpiral(modifier = Modifier.align(Alignment.TopEnd).size(260.dp))
        ScreenContent(
            state,
            items,
            offer,
            network,
            profile,
            version,
            notice,
            here,
            checking,
            resumable,
            actions,
        )
    }
}

@Composable
private fun ScreenContent(
    state: SessionState,
    items: List<LibraryItem>,
    offer: SharedOffer?,
    network: NetworkSettings,
    profile: Profile,
    version: String,
    notice: Int?,
    here: Boolean,
    checking: Boolean,
    resumable: Resume?,
    actions: SendActions,
) {
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        var showQr by rememberSaveable { mutableStateOf(false) }
        var showUploads by rememberSaveable { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandHeader(modifier = Modifier.weight(1f).semantics { contentDescription = "Sendo" })
            if (state is SessionState.Sharing) {
                // Panel (C5-21, C5-22): subidas y QR del servidor, a la izquierda de la rueda de ajustes.
                UploadsButton(state.uploadsReceived, onClick = { showUploads = true })
                QrButton(onClick = { showQr = true })
                GearButton(onClick = actions.onSettings)
            }
        }
        if (showQr && state is SessionState.Sharing) QrDialog(state, onClose = { showQr = false })
        if (showUploads && state is SessionState.Sharing) {
            UploadsDialog(state, items, actions, onClose = { showUploads = false })
        }
        if (notice != null) {
            Text(stringResource(notice), color = MaterialTheme.colorScheme.error)
            if (notice == R.string.location_off) {
                OutlinedButton(
                    onClick = actions.onOpenLocationSettings,
                    modifier = Modifier.heightIn(min = BigButton),
                ) {
                    Text(stringResource(R.string.open_location_settings))
                }
            }
        }
        when (state) {
            SessionState.Idle -> IdleContent(offer, network, profile, here, checking, resumable, actions)
            SessionState.StartingNetwork -> Text(stringResource(R.string.starting_network))
            is SessionState.Sharing -> SharingContent(state, items, actions)
            is SessionState.Finished -> FinishedContent(state, resumable, actions)
            is SessionState.Failed -> FailedContent(state, actions)
        }
        Text(
            stringResource(R.string.version_label, version),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, letterSpacing = 2.sp),
            color = SendoColors.GreyDim,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/**
 * Crear un servidor por pasos (v2, fase 1). 1: el nombre que ve la gente. 2: dónde. «En la red actual» solo si esta Wi-Fi no tiene servidor ([here]);
 * «Crear mi red propia», siempre. Nombre y contraseña de la Wi-Fi propia solo se piden si Android
 * deja elegirlos (17 o superior); si no, los pone el sistema y se ven al crearla.
 */
@Composable
private fun IdleContent(
    offer: SharedOffer?,
    network: NetworkSettings,
    profile: Profile,
    here: Boolean,
    checking: Boolean,
    resumable: Resume?,
    actions: SendActions,
) {
    var step by rememberSaveable { mutableIntStateOf(1) }
    // v2: al crear, si hay un servidor parado se pregunta antes si se quiere reactivar.
    var resumeAsked by rememberSaveable { mutableStateOf(false) }
    if (resumable != null && !resumeAsked) {
        ResumeDialog(
            resumable,
            onResume = {
                resumeAsked = true
                actions.onResume(SendMode.of(resumable.mode))
            },
            onFresh = {
                resumeAsked = true
                actions.onForgetResume()
            },
            onDismiss = { resumeAsked = true },
        )
    }
    // v2: cada vez que se entra en «¿Dónde crearlo?» se vuelve a mirar la red (y mientras se está
    // aquí, la app sigue los cambios de Wi-Fi).
    LaunchedEffect(step) { if (step == 2) actions.onCheckNetwork() }
    if (offer != null) {
        Text(
            pluralStringResource(R.plurals.shared_title, offer.files.size, offer.files.size),
            style = MaterialTheme.typography.bodyLarge,
        )
        offer.files.take(PREVIEW_COUNT).forEach { Text(it.name, style = MaterialTheme.typography.titleMedium) }
        if (offer.files.size > PREVIEW_COUNT) {
            Text(stringResource(R.string.and_more, offer.files.size - PREVIEW_COUNT))
        }
    }
    if (step == 1) {
        // El nombre que ve la gente, libre («server 1»); no es una dirección. Los enlaces y el QR van
        // siempre por IP; `nombre.local` llegará como dirección opcional (fase 3).
        val next = {
            actions.onProfileChange(profile.copy(serverName = Names.cleanLine(profile.serverName, Names.SERVER_MAX)))
            step = 2
        }
        Text(stringResource(R.string.create_step1), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = profile.serverName,
            onValueChange = { actions.onProfileChange(profile.copy(serverName = it.take(Names.SERVER_MAX))) },
            label = { Text(stringResource(R.string.server_name)) },
            placeholder = { Text(stringResource(R.string.server_name_placeholder)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { next() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = next, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
            Text(stringResource(R.string.create_next))
        }
        if (offer == null) {
            TextButton(onClick = actions.onBackHome, modifier = Modifier.heightIn(min = BigButton)) {
                Text(stringResource(R.string.cancel))
            }
        }
    } else {
        var ownOpen by rememberSaveable { mutableStateOf(false) }
        Text(stringResource(R.string.create_step2), style = MaterialTheme.typography.headlineSmall)
        AnimatedVisibility(visible = checking && !here, enter = Appear, exit = Disappear) {
            Text(
                stringResource(R.string.create_checking_wifi),
                style = MaterialTheme.typography.bodySmall,
                color = SendoColors.Grey,
            )
        }
        if (here) {
            OutlinedButton(onClick = {
                actions.onChoose(SendMode.SAME_WIFI)
            }, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
                Text(stringResource(R.string.send_same_wifi))
            }
            Text(stringResource(R.string.send_same_wifi_hint), style = MaterialTheme.typography.bodySmall)
        }
        Button(onClick = {
            if (LocalOnlyHotspotSource.customSupported) ownOpen = !ownOpen else actions.onChoose(SendMode.OWN_NETWORK)
        }, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
            Text(stringResource(R.string.create_own))
        }
        Text(stringResource(R.string.send_own_network_hint), style = MaterialTheme.typography.bodySmall)
        if (!LocalOnlyHotspotSource.customSupported) {
            Text(stringResource(R.string.network_system_chooses), style = MaterialTheme.typography.bodySmall)
        } else {
            // Nombre y contraseña de la Wi-Fi propia: se despliegan bajo el botón.
            AnimatedVisibility(visible = ownOpen, enter = Appear, exit = Disappear) {
                Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    val ok = remember(network) {
                        HotspotCredentialRules.problems(network.name, network.password).isEmpty()
                    }
                    NetworkCard(network, actions.onNetworkChange)
                    Button(
                        onClick = { actions.onChoose(SendMode.OWN_NETWORK) },
                        enabled = ok,
                        modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
                    ) {
                        Text(stringResource(R.string.create_own_go))
                    }
                }
            }
        }
        TextButton(onClick = { step = 1 }, modifier = Modifier.heightIn(min = BigButton)) {
            Text(stringResource(R.string.create_back))
        }
    }
    if (offer != null) {
        OutlinedButton(onClick = actions.onCancelOffer, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
            Text(stringResource(R.string.cancel))
        }
    }
}

/** Icono de QR (tres esquinas y unos puntos), dibujado: la app no usa paquetes de iconos. */
@Composable
internal fun QrButton(onClick: () -> Unit) {
    val label = stringResource(R.string.qr_show)
    TextButton(onClick = onClick, modifier = Modifier.size(BigButton).semantics { contentDescription = label }) {
        val color = MaterialTheme.colorScheme.onBackground
        Canvas(modifier = Modifier.size(24.dp)) { drawQrGlyph(color) }
    }
}

/** Los QR del servidor a pantalla completa, con el brillo al máximo para leerlos bien. */
@Composable
internal fun QrDialog(state: SessionState.Sharing, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.qr_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = BigButton)) {
                    Text(stringResource(R.string.qr_close))
                }
            }
            QrSection(state)
        }
    }
}

/**
 * QR para que otro se una al servidor en el que estás de visita: el mismo enlace que abriste.
 * La contraseña de la Wi-Fi no la sabe la app aquí; la página «¿Quieres que otro se una?» la da.
 */
@Composable
internal fun VisitorQrDialog(link: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.qr_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = BigButton)) {
                    Text(stringResource(R.string.qr_close))
                }
            }
            FramedQr(text = link, size = 260.dp)
            Text(stringResource(R.string.visitor_qr_hint), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Nombre y contraseña de la red propia (N6-01). Solo Android 17 o superior deja elegirlos. */
@Composable
private fun NetworkCard(settings: NetworkSettings, onChange: (NetworkSettings) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle(stringResource(R.string.network_title))
            if (LocalOnlyHotspotSource.customSupported) {
                NetworkFields(settings, onChange)
            } else {
                Text(stringResource(R.string.network_unsupported), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun NetworkFields(settings: NetworkSettings, onChange: (NetworkSettings) -> Unit) {
    val problems = remember(settings) { HotspotCredentialRules.problems(settings.name, settings.password) }
    var visible by rememberSaveable { mutableStateOf(false) }
    val nameError = CredentialProblem.SSID_TOO_LONG in problems
    OutlinedTextField(
        value = settings.name,
        onValueChange = { onChange(settings.copy(name = it)) },
        label = { Text(stringResource(R.string.network_name)) },
        placeholder = { Text(stringResource(R.string.network_name_placeholder)) },
        singleLine = true,
        isError = nameError,
        supportingText = if (nameError) {
            { Text(stringResource(R.string.network_name_too_long)) }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
    )
    val passError = problems.firstOrNull { it != CredentialProblem.SSID_TOO_LONG }
    OutlinedTextField(
        value = settings.password,
        onValueChange = { onChange(settings.copy(password = it)) },
        label = { Text(stringResource(R.string.network_password)) },
        placeholder = { Text(stringResource(R.string.network_password_placeholder)) },
        singleLine = true,
        isError = passError != null,
        supportingText = if (passError != null) {
            { Text(passwordProblemText(passError)) }
        } else {
            null
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) {
                Text(stringResource(if (visible) R.string.hide else R.string.show))
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Text(stringResource(R.string.network_hint), style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun passwordProblemText(problem: CredentialProblem): String = when (problem) {
    CredentialProblem.PASS_TOO_SHORT -> stringResource(R.string.network_password_short, HotspotCredentialRules.MIN_PASS)
    CredentialProblem.PASS_TOO_LONG -> stringResource(R.string.network_password_long, HotspotCredentialRules.MAX_PASS)
    CredentialProblem.PASS_WEAK -> stringResource(R.string.network_password_weak)
    else -> stringResource(R.string.network_password_ascii)
}

@Composable
internal fun AllowRoomsRow(profile: Profile, onChange: (Profile) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.allow_rooms),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = profile.allowRooms, onCheckedChange = { onChange(profile.copy(allowRooms = it)) })
    }
}

/** Cifrado de la red propia (C5-06): WPA3 protege también frente a quien prueba contraseñas sin conectarse. */
@Composable
private fun SecurityLine(security: WifiSecurity) {
    val text = when (security) {
        WifiSecurity.WPA3 -> stringResource(R.string.security_wpa3)
        WifiSecurity.WPA3_TRANSITION -> stringResource(R.string.security_wpa3_transition)
        WifiSecurity.WPA2 -> stringResource(R.string.security_wpa2)
        WifiSecurity.OPEN -> stringResource(R.string.security_open)
    }
    Text(text, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ColumnScope.SharingContent(state: SessionState.Sharing, items: List<LibraryItem>, actions: SendActions) {
    KeepScreenOn()
    state.fallbackFrom?.let {
        Text(stringResource(R.string.fallback_notice, networkErrorText(it)), color = MaterialTheme.colorScheme.error)
    }
    // Normalmente aquí ya se ven las salas (HostRooms); esto solo sale mientras arrancan.
    if (state.hostChatUrl == null) Text(stringResource(R.string.starting_network))
    StatusLine(state, items)
}

/**
 * Bloque «Servidor» de Ajustes con el servidor en marcha (C5-22): quién crea salas, subidas de
 * visitantes, modo estación y «Detener». El puente entre redes tiene su propia sección.
 */
@Composable
fun ColumnScope.ServerSettings(
    profile: Profile,
    uploadsAllowed: Boolean,
    actions: SendActions,
    /** Red del local (router y repetidores): todos crean salas, sin interruptor (R7-08). */
    local: Boolean,
    onStop: () -> Unit,
) {
    if (!local) AllowRoomsRow(profile, actions.onProfileChange)
    // Modo estación (R7-09): un móvil fijo junto al router.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.station),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = profile.station,
            onCheckedChange = { actions.onProfileChange(profile.copy(station = it)) },
        )
    }
    if (profile.station) StationBattery()
    VisitorsRow(profile.allowVisitors) { actions.onProfileChange(profile.copy(allowVisitors = it)) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.allow_uploads),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = uploadsAllowed, onCheckedChange = actions.onUploadsAllowed)
    }
    HorizontalDivider()
    OutlinedButton(
        onClick = onStop,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
    ) {
        Text(stringResource(R.string.stop_server), color = MaterialTheme.colorScheme.error)
    }
}

/**
 * Con el servidor en marcha, la app son sus salas (C5-23): la misma página que ven los demás y, en
 * la barra de arriba a la derecha, subidas (↑), QR y ajustes. Sin panel intermedio.
 */
@Composable
fun HostRooms(
    state: SessionState.Sharing,
    items: List<LibraryItem>,
    url: String,
    profile: Profile,
    actions: SendActions,
) {
    // En modo estación la pantalla se puede apagar: el servicio mantiene el servidor (R7-09).
    if (!profile.station) KeepScreenOn()
    var showQr by rememberSaveable { mutableStateOf(false) }
    var showUploads by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val fallback = state.fallbackFrom?.let { stringResource(R.string.fallback_notice, networkErrorText(it)) }
    LaunchedEffect(fallback) {
        if (fallback != null) Toast.makeText(context, fallback, Toast.LENGTH_LONG).show()
    }
    ChatWebScreen(
        url = url,
        onClose = null,
        title = profile.serverName.ifBlank { ChatHub.DEFAULT_SERVER_NAME },
        onShareFiles = { _, room, _, kind -> actions.onAddFilesToRoom(room, kind) },
    ) {
        UploadsButton(state.uploadsReceived, onClick = { showUploads = true })
        QrButton(onClick = { showQr = true })
        GearButton(onClick = actions.onSettings)
    }
    if (showQr) QrDialog(state, onClose = { showQr = false })
    if (showUploads) UploadsDialog(state, items, actions, onClose = { showUploads = false })
}

/** Icono de subir (flecha arriba) con cuántos archivos han subido los visitantes. */
@Composable
internal fun UploadsButton(count: Int, onClick: () -> Unit) {
    val label = stringResource(R.string.uploads_show)
    TextButton(onClick = onClick, modifier = Modifier.size(BigButton).semantics { contentDescription = label }) {
        Box {
            val color = MaterialTheme.colorScheme.onBackground
            Canvas(modifier = Modifier.size(24.dp)) {
                val w = size.width
                val stroke = w * 0.11f
                drawLine(color, Offset(w / 2, w * 0.12f), Offset(w / 2, w * 0.72f), stroke)
                drawLine(color, Offset(w / 2, w * 0.12f), Offset(w * 0.22f, w * 0.4f), stroke)
                drawLine(color, Offset(w / 2, w * 0.12f), Offset(w * 0.78f, w * 0.4f), stroke)
                drawLine(color, Offset(w * 0.15f, w * 0.9f), Offset(w * 0.85f, w * 0.9f), stroke)
            }
            if (count > 0) {
                Text(
                    count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = SendoColors.OnGreen,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 10.dp, y = (-8).dp)
                        .background(SendoColors.Green, RoundedCornerShape(50))
                        .padding(horizontal = 5.dp),
                )
            }
        }
    }
}

/** Archivos del servidor: lo que han subido los visitantes y «Subir archivos» del host. */
@Composable
internal fun UploadsDialog(
    state: SessionState.Sharing,
    items: List<LibraryItem>,
    actions: SendActions,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // v2: lista perezosa: con muchos archivos solo se dibujan (y piden miniatura) los que se ven.
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding(),
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item { UploadsHeader(state, items.size, actions, onClose) }
            if (items.isEmpty()) {
                item { Text(stringResource(R.string.library_empty), style = MaterialTheme.typography.bodyMedium) }
            }
            items(items, key = { it.id }) { LibraryRow(it, actions) }
        }
    }
}

@Composable
private fun UploadsHeader(state: SessionState.Sharing, count: Int, actions: SendActions, onClose: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.uploads_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = BigButton)) {
                Text(stringResource(R.string.qr_close))
            }
        }
        Text(
            pluralStringResource(R.plurals.uploads_by_visitors, state.uploadsReceived, state.uploadsReceived),
            style = MaterialTheme.typography.titleMedium,
        )
        Button(onClick = actions.onAddFiles, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
            Text(stringResource(R.string.add_files))
        }
        SectionTitle(pluralStringResource(R.plurals.library_title, count, count))
    }
}

/** C5-09: une este chat con el de otro Sendo cercano por Bluetooth (Ajustes › Puente entre redes). */
@Composable
internal fun ColumnScope.BridgeSection(state: BridgeState, actions: SendActions) {
    when (state) {
        BridgeState.Off -> BridgeButtons(actions)

        is BridgeState.Hosting -> {
            Text(stringResource(R.string.bridge_hosting), style = MaterialTheme.typography.bodyMedium)
            FramedQr(text = state.qr, size = 220.dp, modifier = Modifier.align(Alignment.CenterHorizontally))
            BridgeCount(state.links)
            OutlinedButton(onClick = actions.onBridgeStop, modifier = Modifier.heightIn(min = BigButton)) {
                Text(stringResource(R.string.bridge_stop))
            }
        }

        BridgeState.Joining -> {
            Text(stringResource(R.string.bridge_joining), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = actions.onBridgeStop, modifier = Modifier.heightIn(min = BigButton)) {
                Text(stringResource(R.string.cancel))
            }
        }

        is BridgeState.Linked -> {
            BridgeCount(state.links)
            OutlinedButton(onClick = actions.onBridgeStop, modifier = Modifier.heightIn(min = BigButton)) {
                Text(stringResource(R.string.bridge_stop))
            }
        }

        is BridgeState.Failed -> {
            Text(
                stringResource(R.string.bridge_failed, state.reason),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            BridgeButtons(actions)
        }
    }
}

@Composable
private fun BridgeButtons(actions: SendActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = {
            actions.onBridge(BridgeAction.HOST)
        }, modifier = Modifier.heightIn(min = BigButton)) { Text(stringResource(R.string.bridge_host)) }
        OutlinedButton(onClick = {
            actions.onBridge(BridgeAction.PHOTO)
        }, modifier = Modifier.heightIn(min = BigButton)) {
            Text(stringResource(R.string.bridge_join))
        }
    }
    TextButton(onClick = { actions.onBridge(BridgeAction.GALLERY) }) {
        Text(stringResource(R.string.bridge_gallery))
    }
}

@Composable
private fun BridgeCount(count: Int) {
    Text(
        if (count == 0) {
            stringResource(R.string.bridge_waiting)
        } else {
            pluralStringResource(R.plurals.bridge_linked, count, count)
        },
        style = MaterialTheme.typography.titleMedium,
        color = if (count > 0) SendoColors.GreenLight else MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun StatusLine(state: SessionState.Sharing, items: List<LibraryItem>) {
    val transfer = state.transfer
    val name = transfer?.let { t -> items.firstOrNull { it.id == t.itemId }?.file?.name }
    val status = when {
        transfer != null && name != null -> stringResource(R.string.sending_file, name)
        state.peerOpened -> stringResource(R.string.peer_opened)
        else -> stringResource(R.string.waiting)
    }
    Text(status, style = MaterialTheme.typography.titleMedium)
    val progress = transfer?.total?.takeIf { it > 0 && name != null }?.let { transfer.sent.toFloat() / it }
    if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    if (state.completedDownloads > 0 || state.uploadsReceived > 0) {
        Text(
            pluralStringResource(R.plurals.downloads_count, state.completedDownloads, state.completedDownloads) +
                " · " + pluralStringResource(R.plurals.uploads_count, state.uploadsReceived, state.uploadsReceived),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun LibraryRow(item: LibraryItem, actions: SendActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Thumbnail(item)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FileName(item, MaterialTheme.typography.titleMedium)
                LibraryDetails(item, actions)
            }
        }
    }
}

/**
 * Nombre en una línea (v2): si lo puso el sistema (IMG_2026…), recortado con «…»; si lo escribió
 * alguien, entero y se desliza con el dedo.
 */
@Composable
private fun FileName(item: LibraryItem, style: TextStyle) {
    if (item.autoName) {
        Text(item.file.name, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    } else {
        Text(
            item.file.name,
            style = style,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        )
    }
}

/** Miniatura cuadrada de fotos y vídeos (como en la galería); el resto, sin imagen. */
@Composable
private fun Thumbnail(item: LibraryItem) {
    val image by produceState<ImageBitmap?>(null, item.id) {
        value = AppThumbnails.of(item)?.let { bytes ->
            withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
        }
    }
    val shown = image ?: return
    Image(
        bitmap = shown,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)),
    )
}

/** Miniaturas de la lista de la app: las mismas reglas y caché que las de la galería. */
private val AppThumbnails = Thumbnails()

@Composable
private fun LibraryDetails(item: LibraryItem, actions: SendActions) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val owner = when (val o = item.owner) {
            Owner.Host -> stringResource(R.string.owner_you)
            is Owner.Visitor -> stringResource(R.string.owner_visitor, o.nickname)
        }
        val size = item.file.size?.let(ReceptorPage::humanSize) ?: stringResource(R.string.size_unknown)
        Text("$size · $owner", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item.owner is Owner.Visitor) {
                TextButton(onClick = { actions.onSave(item) }) { Text(stringResource(R.string.save)) }
            }
            TextButton(onClick = { actions.onRemove(item) }) { Text(stringResource(R.string.remove)) }
        }
    }
}

@Composable
private fun ColumnScope.QrSection(state: SessionState.Sharing) {
    val net = state.net
    val ssid = net.ssid
    val link = state.linkQr
    val wifiQr = state.wifiQr
    if (net.mode == NetMode.HOTSPOT_LOCAL && ssid != null && wifiQr != null) {
        // Modo A: dos pasos numerados. Brillo al máximo para que la cámara lea bien los códigos.
        MaxBrightness()
        SectionTitle(stringResource(R.string.step1_title))
        Text(stringResource(R.string.step1_explain), style = MaterialTheme.typography.bodyMedium)
        FramedQr(text = wifiQr, size = 240.dp, modifier = Modifier.align(Alignment.CenterHorizontally))
        SelectionContainer {
            Column {
                Text(stringResource(R.string.network_label, ssid), style = BigMono)
                net.passphrase?.let { Text(stringResource(R.string.password_label, it), style = BigMono) }
            }
        }
        net.security?.let { SecurityLine(it) }
        SectionTitle(stringResource(R.string.step2_title))
        Text(stringResource(R.string.step2_explain), style = MaterialTheme.typography.bodyMedium)
        FramedQr(text = link, size = 240.dp, modifier = Modifier.align(Alignment.CenterHorizontally))
        SelectionContainer { Text(link, style = BigMono, color = SendoColors.GreenLight) }
        Text(stringResource(R.string.hotspot_warning), style = MaterialTheme.typography.bodySmall)
    } else {
        Text(
            stringResource(
                if (net.mode == NetMode.TETHERING) R.string.instructions_hotspot else R.string.instructions_wifi,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        FramedQr(text = link, size = 260.dp, modifier = Modifier.align(Alignment.CenterHorizontally))
        SelectionContainer { Text(link, style = BigMono, color = SendoColors.GreenLight) }
    }
}

/** «¿Reactivar el servidor anterior?» al crear uno (v2): qué vuelve y qué no. */
@Composable
private fun ResumeDialog(resumable: Resume, onResume: () -> Unit, onFresh: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.resume_title, resumable.name)) },
        text = { Text(resumeSummary(resumable)) },
        confirmButton = { Button(onClick = onResume) { Text(stringResource(R.string.resume_yes)) } },
        dismissButton = { TextButton(onClick = onFresh) { Text(stringResource(R.string.resume_fresh)) } },
    )
}

/** Lo que vuelve al reactivar: salas, archivos y el mismo enlace; las subidas de otros no. */
@Composable
private fun resumeSummary(resumable: Resume): String = listOfNotNull(
    resumable.rooms.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.resume_rooms, it, it) },
    resumable.files.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.resume_files, it, it) },
    stringResource(R.string.resume_hint),
).joinToString("\n")

@Composable
private fun FinishedContent(state: SessionState.Finished, resumable: Resume?, actions: SendActions) {
    val text = when (state.reason) {
        EndReason.IDLE -> R.string.finished_idle
        EndReason.NETWORK_LOST -> R.string.finished_network_lost
        EndReason.YIELDED -> R.string.local_yielded
        EndReason.EXPIRED -> R.string.error_expired
    }
    Text(stringResource(text))
    if (state.completedDownloads > 0) {
        Text(pluralStringResource(R.plurals.downloads_count, state.completedDownloads, state.completedDownloads))
    }
    // v2: el servidor parado se puede reactivar tal como estaba.
    if (resumable != null) {
        Text(resumeSummary(resumable), style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = { actions.onResume(SendMode.of(resumable.mode)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
        ) {
            Text(stringResource(R.string.resume_yes))
        }
        OutlinedButton(onClick = actions.onStop, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
            Text(stringResource(R.string.start_again))
        }
    } else {
        Button(onClick = actions.onStop, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
            Text(stringResource(R.string.start_again))
        }
    }
}

@Composable
private fun FailedContent(state: SessionState.Failed, actions: SendActions) {
    Text(failureText(state.reason))
    // Si se intentaba reactivar, el reintento también reactiva (lo guardado sigue ahí).
    val retry = { mode: SendMode -> if (state.resuming) actions.onResume(mode) else actions.onRetry(state.files, mode) }
    Button(onClick = {
        retry(SendMode.SAME_WIFI)
    }, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
        Text(stringResource(R.string.retry_same_wifi))
    }
    OutlinedButton(
        onClick = { retry(SendMode.OWN_NETWORK) },
        modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
    ) {
        Text(stringResource(R.string.retry_own_network))
    }
    OutlinedButton(onClick = actions.onStop, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
        Text(stringResource(R.string.cancel))
    }
}

private const val PREVIEW_COUNT = 5

private val BigMono
    @Composable get() = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace)

@Composable
private fun failureText(reason: SessionError): String = when (reason) {
    is SessionError.NoNetwork -> networkErrorText(reason.cause)
    is SessionError.ServerFailed -> stringResource(R.string.error_server, reason.cause.message ?: "")
}

@Composable
private fun networkErrorText(cause: Throwable?): String = when (cause) {
    is NetError.NoChannel -> stringResource(R.string.error_hotspot_no_channel)
    is NetError.Incompatible, is NetError.Forbidden -> stringResource(R.string.error_hotspot, cause.message ?: "")
    is TimeoutCancellationException -> stringResource(R.string.error_hotspot_timeout)
    else -> stringResource(R.string.error_no_network)
}

/** Título de sección con el rombo verde. */
@Composable
internal fun SectionTitle(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionMark()
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * QR negro sobre blanco dentro de un marco con un filo verde oscuro. El QR nunca se invierte:
 * muchas cámaras leen mal los códigos claros sobre fondo oscuro.
 */
@Composable
internal fun FramedQr(text: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .border(1.dp, SendoColors.GreenDark, RoundedCornerShape(22.dp))
            .padding(8.dp)
            .background(Color.White, RoundedCornerShape(14.dp))
            .padding(10.dp),
    ) {
        QrCode(text = text, modifier = Modifier.size(size))
    }
}

/** QR sobre fondo blanco, con su margen, dibujado módulo a módulo. */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val qr = remember(text) { QrMatrix.encode(text) }
    Canvas(modifier = modifier) {
        drawRect(Color.White)
        val cell = size.minDimension / qr.size
        for (y in 0 until qr.size) {
            for (x in 0 until qr.size) {
                if (qr.isDark(x, y)) {
                    drawRect(Color.Black, topLeft = Offset(x * cell, y * cell), size = Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
    }
}

@Composable
internal fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** Sube el brillo de esta ventana al máximo mientras se muestran los códigos (S4-02). */
@Composable
internal fun MaxBrightness() {
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        val window = activity?.window
        val previous = window?.attributes?.screenBrightness
        if (window != null) window.attributes = window.attributes.apply { screenBrightness = 1f }
        onDispose {
            if (window != null && previous != null) {
                window.attributes = window.attributes.apply { screenBrightness = previous }
            }
        }
    }
}
