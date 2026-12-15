package io.github.verdux0.sendo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.verdux0.sendo.core.chat.Names
import io.github.verdux0.sendo.core.data.Profile
import io.github.verdux0.sendo.core.data.TEXT_SIZES
import io.github.verdux0.sendo.core.data.textScale

/** Rueda de ajustes, arriba a la derecha de cada pantalla. */
@Composable
fun GearButton(onClick: () -> Unit) {
    val label = stringResource(R.string.settings_title)
    TextButton(
        onClick = onClick,
        modifier = Modifier.size(BigButton).semantics { contentDescription = label },
    ) {
        Text("⚙", fontSize = 26.sp)
    }
}

/** La letra de toda la app crece con el tamaño de Ajustes, sobre el del sistema. */
@Composable
fun ScaledText(size: Int, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val system = LocalConfiguration.current.fontScale
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, system * textScale(size)),
        content = content,
    )
}

/**
 * Ajustes (C5-20, C5-22; v2, fase 3): una sola pantalla cuyos apartados dependen de dónde se abre.
 * Siempre «Usuario» (nickname, color y tamaño de letra; el tamaño se ve al momento) y «Diagnóstico»;
 * al crear y con el servidor en marcha, «Red» ([network]); con el servidor en marcha, «Servidor»
 * ([server]) y «Señal» ([signal]); de visita compartiendo archivos, «Mis archivos compartidos» ([shared]).
 */
@Composable
fun SettingsScreen(
    profile: Profile,
    onSave: (Profile) -> Unit,
    onClose: () -> Unit,
    server: (@Composable ColumnScope.() -> Unit)?,
    diagnostics: (@Composable ColumnScope.() -> Unit)? = null,
    network: (@Composable ColumnScope.() -> Unit)? = null,
    signal: (@Composable ColumnScope.() -> Unit)? = null,
    shared: (@Composable ColumnScope.() -> Unit)? = null,
    nearby: (@Composable ColumnScope.() -> Unit)? = null,
) {
    var text by rememberSaveable { mutableStateOf(profile.nick) }
    var color by rememberSaveable { mutableStateOf(profile.color) }
    var size by rememberSaveable { mutableIntStateOf(profile.textSize) }
    val clean = Names.cleanNick(text)
    ScaledText(size) {
        HomeFrame {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = BigButton)) {
                    Text(stringResource(R.string.settings_close))
                }
            }
            SettingsBlock(stringResource(R.string.settings_user)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(Names.NICK_MAX + 4) },
                    label = { Text(stringResource(R.string.nick_label)) },
                    singleLine = true,
                    isError = clean == null,
                    supportingText = { Text(stringResource(R.string.nick_private)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
                val shown = color.ifEmpty { clean?.let(Names::defaultColor) ?: Names.COLORS.first() }
                ColorChooser(shown, onPick = { color = it })
                SizeChooser(size, onPick = { size = it })
                Button(
                    onClick = { if (clean != null) onSave(profile.copy(nick = clean, color = color, textSize = size)) },
                    enabled = clean != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
                ) {
                    Text(stringResource(R.string.settings_save))
                }
            }
            if (network != null) SettingsBlock(stringResource(R.string.settings_network), content = network)
            // El cuadro «Servidor» solo dentro de las salas propias, con el servidor en marcha.
            if (server != null) SettingsBlock(stringResource(R.string.settings_server), content = server)
            if (signal != null) {
                SettingsBlock(stringResource(R.string.settings_signal), icon = { SignalIcon() }, content = signal)
            }
            if (shared != null) SettingsBlock(stringResource(R.string.settings_shared), content = shared)
            if (nearby != null) SettingsBlock(stringResource(R.string.nearby_title), content = nearby)
            if (diagnostics != null) SettingsBlock(stringResource(R.string.diag_title), content = diagnostics)
        }
    }
}

/** Un cuadro de Ajustes con su título. */
@Composable
private fun SettingsBlock(
    title: String,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                icon?.invoke()
                Text(title, style = MaterialTheme.typography.titleLarge, color = SendoColors.Green)
            }
            content()
        }
    }
}

/** Selector compacto: solo el color elegido; al tocarlo se despliegan todos. */
@Composable
private fun ColorChooser(selected: String, onPick: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    ChooserRow(stringResource(R.string.settings_color), open, onToggle = { open = !open }) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(android.graphics.Color.parseColor(selected)))
                .border(2.dp, SendoColors.White, CircleShape),
        )
    }
    if (open) {
        ColorPicker(selected = selected, onPick = {
            onPick(it)
            open = false
        })
    }
}

/** Selector compacto del tamaño de letra: el elegido; al tocarlo, todos. */
@Composable
private fun SizeChooser(selected: Int, onPick: (Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val names = listOf(R.string.size_0, R.string.size_1, R.string.size_2, R.string.size_3, R.string.size_4)
    ChooserRow(stringResource(R.string.settings_text), open, onToggle = { open = !open }) {
        Text(
            stringResource(names[(selected - TEXT_SIZES.first).coerceIn(0, names.lastIndex)]),
            style = MaterialTheme.typography.titleMedium,
        )
    }
    if (open) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            TEXT_SIZES.forEach { option ->
                val chosen = option == selected
                OutlinedButton(
                    onClick = {
                        onPick(option)
                        open = false
                    },
                    border = BorderStroke(
                        if (chosen) 2.dp else 1.dp,
                        if (chosen) SendoColors.Green else SendoColors.Line,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = BigButton),
                ) {
                    Text(
                        "A",
                        fontSize = (14 + option * 4).sp,
                        color = if (chosen) SendoColors.GreenLight else SendoColors.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChooserRow(label: String, open: Boolean, onToggle: () -> Unit, value: @Composable () -> Unit) {
    OutlinedButton(onClick = onToggle, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        value()
        Text(if (open) "  ▴" else "  ▾", color = SendoColors.Grey)
    }
}

/** Ajustes encima de lo que haya (las salas siguen abiertas debajo, sin recargarse). */
@Composable
fun SettingsDialog(
    profile: Profile,
    onSave: (Profile) -> Unit,
    onClose: () -> Unit,
    server: (@Composable ColumnScope.() -> Unit)?,
    diagnostics: (@Composable ColumnScope.() -> Unit)? = null,
    network: (@Composable ColumnScope.() -> Unit)? = null,
    signal: (@Composable ColumnScope.() -> Unit)? = null,
    shared: (@Composable ColumnScope.() -> Unit)? = null,
    nearby: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SettingsScreen(profile, onSave, onClose, server, diagnostics, network, signal, shared, nearby)
    }
}
