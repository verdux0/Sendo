package io.github.verdux0.sendo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.verdux0.sendo.core.chat.Names
import io.github.verdux0.sendo.core.network.FoundServer

/** Pantalla con el fondo y la espiral de la marca, y el contenido en columna con scroll. */
@Composable
internal fun HomeFrame(content: @Composable ColumnScope.() -> Unit) {
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CornerSpiral(modifier = Modifier.align(Alignment.TopEnd).size(260.dp))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            BrandHeader()
            content()
        }
    }
}

/**
 * Paso 1 (C5-14): el pase. Solo un nickname, el mismo para el chat y los archivos. Es obligatorio
 * y no se pide nada más: ni nombre real, ni teléfono, ni correo.
 */
@Composable
fun NickScreen(initial: String, initialColor: String, onSave: (String, String) -> Unit, onCancel: (() -> Unit)?) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var color by rememberSaveable { mutableStateOf(initialColor) }
    var tried by rememberSaveable { mutableStateOf(false) }
    val clean = Names.cleanNick(text)
    val submit = {
        tried = true
        if (clean != null) onSave(clean, color)
    }
    HomeFrame {
        GeometryArt(modifier = Modifier.fillMaxWidth().height(140.dp))
        Text(stringResource(R.string.nick_title), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(Names.NICK_MAX + 4) },
            label = { Text(stringResource(R.string.nick_label)) },
            singleLine = true,
            isError = tried && clean == null,
            supportingText = {
                Text(
                    stringResource(
                        R.string.nick_rules,
                        Names.NICK_MIN,
                        Names.NICK_MAX,
                    ),
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.nick_color), style = MaterialTheme.typography.titleSmall)
        ColorPicker(selected = color.ifEmpty { clean?.let(Names::defaultColor).orEmpty() }, onPick = { color = it })
        Button(
            onClick = submit,
            enabled = text.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
        ) {
            Text(stringResource(R.string.nick_save))
        }
        if (onCancel != null) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

/** Los colores del chat para el nickname (la misma paleta que la web). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorPicker(selected: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Names.COLORS.forEach { hex ->
            val color = Color(android.graphics.Color.parseColor(hex))
            val chosen = hex == selected
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(if (chosen) 3.dp else 0.dp, if (chosen) SendoColors.White else color, CircleShape)
                    .clickable { onPick(hex) }
                    .semantics { contentDescription = hex },
            )
        }
    }
}

/** Lo que la pantalla de inicio puede pedir; lo resuelve [MainActivity]. */
class HomeActions(
    val onScanQr: () -> Unit,
    val onPickQrPhoto: () -> Unit,
    val onJoinText: (String) -> Unit,
    val onOpenWifiSettings: () -> Unit,
    val onChangeNick: () -> Unit,
    val onJoin: () -> Unit,
    val onBack: () -> Unit,
    val onCreate: () -> Unit,
    /** Fuera de la red con servidor: crear la red propia (sin la opción «aquí»). */
    val onCreateOwn: () -> Unit,
    /** Fuera de la red con servidor: unirse con el QR de otra red. */
    val onJoinOther: () -> Unit,
    val onStayOutside: () -> Unit,
    val onOpenPeer: (String) -> Unit,
    val onCheckAntenna: () -> Unit,
)

/** «Hay una antena mejor» (C5-17). */
sealed interface AntennaCheck {
    data object Idle : AntennaCheck

    data object Checking : AntennaCheck

    data object NoPermission : AntennaCheck

    data object Best : AntennaCheck

    data class Better(val found: BetterAntenna) : AntennaCheck
}

/** Resultado del último intento de unirse, para explicarlo en pantalla. */
sealed interface JoinProblem {
    data object NotSendo : JoinProblem

    data object NoQrFound : JoinProblem

    data object NoCamera : JoinProblem

    data class WifiFirst(val ssid: String) : JoinProblem

    /** Conectado (o no) a la Wi-Fi del QR, pero allí no responde ningún Sendo. */
    data class NoServerThere(val ssid: String) : JoinProblem
}

/**
 * Unirse / Crear (v2, fase 1). Normal: «Unirse» y «Crear». En modo «fuera» (hay servidor en esta
 * Wi-Fi y se ha dicho que no): crear la red propia, unirse con QR a otra o quedarse fuera. Nunca
 * se ofrece crear un segundo servidor en una red que ya tiene uno.
 */
@Composable
fun HomeScreen(
    nick: String,
    nickColor: Color,
    local: LocalLookup,
    outside: Boolean,
    version: String,
    actions: HomeActions,
) {
    HomeFrame {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                nick,
                style = MaterialTheme.typography.headlineMedium,
                color = nickColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            GearButton(onClick = actions.onChangeNick)
        }
        GeometryArt(modifier = Modifier.fillMaxWidth().height(180.dp))
        val server = (local as? LocalLookup.Found)?.server
        if (outside && server != null) {
            Text(
                stringResource(R.string.outside_title, server.name),
                style = MaterialTheme.typography.titleMedium,
            )
            Button(onClick = actions.onCreateOwn, modifier = Modifier.fillMaxWidth().heightIn(min = HomeButton)) {
                Text(stringResource(R.string.create_own), style = MaterialTheme.typography.titleLarge)
            }
            Text(stringResource(R.string.create_own_leaves), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(
                onClick = actions.onJoinOther,
                modifier = Modifier.fillMaxWidth().heightIn(min = HomeButton),
            ) {
                Text(stringResource(R.string.join_other_qr), style = MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = actions.onStayOutside, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
                Text(stringResource(R.string.stay_outside))
            }
        } else {
            Button(onClick = actions.onJoin, modifier = Modifier.fillMaxWidth().heightIn(min = HomeButton)) {
                Text(stringResource(R.string.home_join), style = MaterialTheme.typography.titleLarge)
            }
            OutlinedButton(onClick = actions.onCreate, modifier = Modifier.fillMaxWidth().heightIn(min = HomeButton)) {
                Text(stringResource(R.string.home_create), style = MaterialTheme.typography.titleLarge)
            }
            when {
                local == LocalLookup.Searching -> Text(
                    stringResource(R.string.home_searching),
                    style = MaterialTheme.typography.bodySmall,
                    color = SendoColors.Grey,
                )

                server != null -> {
                    HomeSection(stringResource(R.string.home_on_network))
                    PeerCard(server, actions)
                }
            }
        }
        Text(
            stringResource(R.string.version_label, version),
            style = MaterialTheme.typography.labelSmall,
            color = SendoColors.GreyDim,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/**
 * «Unirse» (v2, fase 1). Si en esta Wi-Fi hay servidor, su nombre y la pregunta de si entrar; si
 * no (o se pide otra red), el lector de QR: cámara, foto o enlace pegado. Abajo, la red.
 */
@Composable
fun JoinScreen(
    localServer: FoundServer?,
    joiningWifi: String?,
    problem: JoinProblem?,
    signal: SignalInfo?,
    antenna: AntennaCheck,
    bridge: BridgeCaps,
    actions: HomeActions,
) {
    HomeFrame {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.join_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = actions.onBack, modifier = Modifier.heightIn(min = BigButton)) {
                Text(stringResource(R.string.back_home))
            }
            GearButton(onClick = actions.onChangeNick)
        }
        if (localServer != null) {
            LocalServerCard(localServer, actions)
        } else {
            JoinCard(joiningWifi, problem, actions)
        }
        HomeSection(stringResource(R.string.diag_title))
        SignalCard(signal, antenna, actions)
        BridgeCard(bridge)
    }
}

/** Botones del inicio: aún más grandes que los demás. */
private val HomeButton = 72.dp

@Composable
private fun HomeSection(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionMark()
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** Un servidor Sendo encontrado en la red (C5-18): se entra con el mismo pase. */
@Composable
private fun PeerCard(server: FoundServer, actions: HomeActions) {
    Card(onClick = { actions.onOpenPeer(server.link) }, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("#", style = MaterialTheme.typography.headlineSmall, color = SendoColors.Green)
            Column(modifier = Modifier.weight(1f)) {
                Text(server.name, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.peer_hint), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Señal de la Wi-Fi y antena mejor (C5-17). La velocidad se mide en #ayuda. */
@Composable
private fun SignalCard(signal: SignalInfo?, antenna: AntennaCheck, actions: HomeActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (signal == null) {
                Text(stringResource(R.string.signal_none), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            val names = listOf(
                R.string.signal_0,
                R.string.signal_1,
                R.string.signal_2,
                R.string.signal_3,
                R.string.signal_4,
            )
            val level = stringResource(names[signal.level.coerceIn(0, names.lastIndex)])
            Text(
                stringResource(R.string.signal_line, level, signal.rssi),
                style = MaterialTheme.typography.titleMedium,
                color = if (signal.level >= 3) SendoColors.GreenLight else SendoColors.White,
            )
            when (antenna) {
                AntennaCheck.Idle -> Unit

                AntennaCheck.Checking -> Text(stringResource(R.string.antenna_checking))

                AntennaCheck.NoPermission -> Text(stringResource(R.string.antenna_denied))

                AntennaCheck.Best -> Text(stringResource(R.string.antenna_best))

                is AntennaCheck.Better -> Text(
                    stringResource(R.string.antenna_found, antenna.found.rssi, antenna.found.current),
                    color = SendoColors.Green,
                )
            }
            OutlinedButton(
                onClick = actions.onCheckAntenna,
                enabled = antenna != AntennaCheck.Checking,
                modifier = Modifier.heightIn(min = BigButton),
            ) {
                Text(stringResource(R.string.antenna_check))
            }
            Text(stringResource(R.string.diag_speed), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Hay servidor en esta Wi-Fi: se dice cuál y se pregunta si entrar. */
@Composable
private fun LocalServerCard(server: FoundServer, actions: HomeActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.join_here_question, server.name), style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = { actions.onOpenPeer(server.link) },
                modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
            ) {
                Text(stringResource(R.string.join_here_yes))
            }
            TextButton(onClick = actions.onJoinOther, modifier = Modifier.heightIn(min = BigButton)) {
                Text(stringResource(R.string.join_other_qr))
            }
        }
    }
}

@Composable
private fun JoinCard(joiningWifi: String?, problem: JoinProblem?, actions: HomeActions) {
    var link by rememberSaveable { mutableStateOf("") }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (joiningWifi != null) {
                Text(
                    stringResource(R.string.join_connecting, joiningWifi),
                    style = MaterialTheme.typography.titleMedium,
                    color = SendoColors.Green,
                )
            }
            Text(stringResource(R.string.join_explain), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = actions.onScanQr, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
                Text(stringResource(R.string.join_scan))
            }
            OutlinedButton(
                onClick = actions.onPickQrPhoto,
                modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
            ) {
                Text(stringResource(R.string.join_photo))
            }
            OutlinedTextField(
                value = link,
                onValueChange = { link = it.take(MAX_LINK) },
                label = { Text(stringResource(R.string.join_link_label)) },
                placeholder = { Text("http://…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { actions.onJoinText(link) }),
                trailingIcon = {
                    TextButton(onClick = { actions.onJoinText(link) }, enabled = link.isNotBlank()) {
                        Text(stringResource(R.string.join_open))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            when (problem) {
                null -> Unit

                JoinProblem.NotSendo -> ProblemText(stringResource(R.string.join_not_sendo))

                JoinProblem.NoQrFound -> ProblemText(stringResource(R.string.join_no_qr))

                JoinProblem.NoCamera -> ProblemText(stringResource(R.string.join_no_camera))

                is JoinProblem.NoServerThere -> ProblemText(stringResource(R.string.join_no_server_there, problem.ssid))

                is JoinProblem.WifiFirst -> {
                    ProblemText(stringResource(R.string.join_wifi_first, problem.ssid))
                    OutlinedButton(
                        onClick = actions.onOpenWifiSettings,
                        modifier = Modifier.heightIn(min = BigButton),
                    ) {
                        Text(stringResource(R.string.open_wifi_settings))
                    }
                }
            }
        }
    }
}

@Composable
private fun ProblemText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

/** C5-07: si este móvil podrá enlazar dos redes de Sendo en la 1.3. Solo informa. */
@Composable
private fun BridgeCard(caps: BridgeCaps) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) {
        Text(stringResource(if (open) R.string.bridge_hide else R.string.bridge_show))
    }
    if (!open) return
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.bridge_title), style = MaterialTheme.typography.titleMedium)
            CapLine(R.string.bridge_ble, caps.ble)
            CapLine(R.string.bridge_l2cap, caps.l2cap)
            CapLine(R.string.bridge_sta_ap, caps.staAp)
            CapLine(R.string.bridge_aware, caps.wifiAware)
            Text(
                stringResource(if (caps.canBridge) R.string.bridge_yes else R.string.bridge_no),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun CapLine(label: Int, value: Boolean?) {
    val answer = when (value) {
        true -> stringResource(R.string.cap_yes)
        false -> stringResource(R.string.cap_no)
        null -> stringResource(R.string.cap_unknown)
    }
    Text(
        stringResource(label) + ": " + answer,
        style = MaterialTheme.typography.bodySmall,
        color = if (value == true) SendoColors.GreenLight else SendoColors.Grey,
    )
}

private const val MAX_LINK = 400
