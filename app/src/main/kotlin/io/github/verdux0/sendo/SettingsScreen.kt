package io.github.verdux0.sendo

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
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

/** Claves de los subniveles de Ajustes. */
private object Level {
    const val USER = "user"
    const val INTERFACE = "interface"
    const val NETWORK = "network"
    const val SERVER = "server"
    const val BRIDGE = "bridge"
    const val SHARED = "shared"
    const val NEARBY = "nearby"
}

/** Una entrada del nivel principal de Ajustes y lo que se ve al entrar. */
private class Section(
    val key: String,
    val title: String,
    val icon: (@Composable () -> Unit)? = null,
    val summary: (@Composable () -> Unit)? = null,
    val content: @Composable ColumnScope.() -> Unit,
)

/**
 * Ajustes (C5-20, C5-22; v2) por niveles. El principal es una lista: arriba, si hay, el cuadro
 * «Enlaces» ([links]); luego una fila por apartado. Al tocar una fila se entra en su subnivel
 * (con «‹» o el gesto atrás se vuelve). Siempre «Usuario», «Interfaz» y «Red» (al menos con el
 * diagnóstico; al crear y con el servidor en marcha, también [network]); con el servidor en marcha,
 * «Servidor» ([server]) y «Puente entre redes» ([bridge]); de visita compartiendo archivos, «Mis
 * archivos compartidos» ([shared]); y los servidores cercanos ([nearby]).
 */
@Composable
fun SettingsScreen(
    profile: Profile,
    onSave: (Profile) -> Unit,
    onClose: () -> Unit,
    server: (@Composable ColumnScope.() -> Unit)?,
    diagnostics: (@Composable ColumnScope.() -> Unit)? = null,
    network: (@Composable ColumnScope.() -> Unit)? = null,
    bridge: (@Composable ColumnScope.() -> Unit)? = null,
    shared: (@Composable ColumnScope.() -> Unit)? = null,
    nearby: (@Composable ColumnScope.() -> Unit)? = null,
    links: List<LinkItem>? = null,
) {
    var level by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable(profile.nick) { mutableStateOf(profile.nick) }
    var color by rememberSaveable(profile.color) { mutableStateOf(profile.color) }
    var size by rememberSaveable(profile.textSize) { mutableIntStateOf(profile.textSize) }
    val clean = Names.cleanNick(text)

    // Se guarda todo junto: el nick solo si es válido (si no, se queda el que había).
    fun save() = onSave(profile.copy(nick = clean ?: profile.nick, color = color, textSize = size))

    // Al salir de «Usuario» (‹ o atrás) se guarda el nick válido que no se haya guardado aún.
    fun back() {
        if (level == Level.USER && clean != null && clean != profile.nick) save()
        level = null
    }
    BackHandler(enabled = level != null) { back() }

    val shownColor = color.ifEmpty { Names.defaultColor(clean ?: profile.nick) }
    val sizeNames = listOf(R.string.size_0, R.string.size_1, R.string.size_2, R.string.size_3, R.string.size_4)
    val sizeName = stringResource(sizeNames[(size - TEXT_SIZES.first).coerceIn(0, sizeNames.lastIndex)])
    val netContent: (@Composable ColumnScope.() -> Unit)? = if (network == null && diagnostics == null) {
        null
    } else {
        {
            network?.invoke(this)
            if (diagnostics != null) {
                if (network != null) HorizontalDivider()
                SubTitle(R.string.diag_title)
                diagnostics()
            }
        }
    }
    val sections = listOfNotNull(
        Section(
            Level.USER,
            stringResource(R.string.settings_user),
            icon = { PersonIcon() },
            summary = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Dot(shownColor, 14.dp)
                    Text(profile.nick, color = hexColor(shownColor), style = MaterialTheme.typography.bodyMedium)
                }
            },
        ) {
            UserContent(text, onText = { text = it }, clean, profile.nick, shownColor, onColor = {
                color = it
                onSave(profile.copy(color = it, textSize = size))
            }, onSave = { save() })
        },
        netContent?.let {
            Section(Level.NETWORK, stringResource(R.string.settings_network), icon = { SignalIcon() }, content = it)
        },
        server?.let {
            Section(Level.SERVER, stringResource(R.string.settings_server), icon = { AntennaIcon() }, content = it)
        },
        bridge?.let {
            Section(Level.BRIDGE, stringResource(R.string.bridge_section), icon = { NodesIcon() }, content = it)
        },
        Section(Level.INTERFACE, stringResource(R.string.settings_interface), summary = { SummaryText(sizeName) }) {
            SizeRow(size, onPick = {
                size = it
                onSave(profile.copy(color = color, textSize = it))
            })
        },
        shared?.let { Section(Level.SHARED, stringResource(R.string.settings_shared), content = it) },
        nearby?.let { Section(Level.NEARBY, stringResource(R.string.nearby_title), content = it) },
    )
    ScaledText(size) {
        HomeFrame {
            AnimatedContent(
                targetState = level,
                transitionSpec = { screenChange(forward = targetState != null) },
                label = "nivel de ajustes",
            ) { now ->
                // Si el apartado ya no existe (p. ej., se detuvo el servidor), se ve la lista.
                val open = sections.firstOrNull { it.key == now }
                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    if (open == null) {
                        MainLevel(sections, links, onOpen = { level = it }, onClose = onClose)
                    } else {
                        SubLevel(open, onBack = { back() })
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.MainLevel(
    sections: List<Section>,
    links: List<LinkItem>?,
    onOpen: (String) -> Unit,
    onClose: () -> Unit,
) {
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
    if (!links.isNullOrEmpty()) LinksCard(links)
    Card(modifier = Modifier.fillMaxWidth()) {
        sections.forEachIndexed { i, section ->
            if (i > 0) HorizontalDivider(color = SendoColors.Line)
            SectionRow(section, onClick = { onOpen(section.key) })
        }
    }
}

/** Una fila del nivel principal: icono, título, resumen corto y «›»; toda la fila se pulsa. */
@Composable
private fun SectionRow(section: Section, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BigButton + 8.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        section.icon?.invoke()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(section.title, style = MaterialTheme.typography.titleMedium)
            section.summary?.invoke()
        }
        GlyphCanvas(Glyph.NEXT, SendoColors.Grey, side = 18.dp)
    }
}

@Composable
private fun ColumnScope.SubLevel(section: Section, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldIcon(Glyph.BACK, stringResource(R.string.settings_back), onBack)
        section.icon?.invoke()
        Text(
            section.title,
            style = MaterialTheme.typography.headlineSmall,
            color = SendoColors.Green,
            modifier = Modifier.weight(1f),
        )
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            section.content(this)
        }
    }
}

@Composable
private fun SummaryText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = SendoColors.Grey)
}

@Composable
private fun Dot(hex: String, size: Dp) {
    Box(modifier = Modifier.size(size).clip(CircleShape).background(hexColor(hex)))
}

/**
 * «Usuario»: el nickname con el círculo de su color dentro del campo (al pulsarlo se despliegan
 * los colores) y ✓ dentro, a la derecha, cuando hay un cambio válido. Sin explicaciones: solo el
 * error si el nick no vale.
 */
@Composable
private fun UserContent(
    text: String,
    onText: (String) -> Unit,
    clean: String?,
    saved: String,
    color: String,
    onColor: (String) -> Unit,
    onSave: () -> Unit,
) {
    OutlinedTextField(
        value = text,
        onValueChange = { onText(it.take(Names.NICK_MAX + 4)) },
        label = { Text(stringResource(R.string.nick_label)) },
        singleLine = true,
        isError = clean == null,
        supportingText = if (clean == null) {
            { Text(stringResource(R.string.nick_rules, Names.NICK_MIN, Names.NICK_MAX)) }
        } else {
            null
        },
        leadingIcon = { ColorDotPicker(color, onPick = onColor) },
        trailingIcon = if (clean != null && clean != saved) {
            { FieldIcon(Glyph.CHECK, stringResource(R.string.settings_save), onSave, tint = SendoColors.Green) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (clean != null && clean != saved) onSave() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** «Interfaz › Tamaño de letra»: las cinco «A», siempre a la vista; se aplica y se guarda al tocar. */
@Composable
private fun SizeRow(selected: Int, onPick: (Int) -> Unit) {
    Text(stringResource(R.string.settings_text), style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        TEXT_SIZES.forEach { option ->
            val chosen = option == selected
            OutlinedButton(
                onClick = { onPick(option) },
                border = BorderStroke(
                    if (chosen) 2.dp else 1.dp,
                    if (chosen) SendoColors.Green else SendoColors.Line,
                ),
                contentPadding = PaddingValues(0.dp),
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

/** Ajustes encima de lo que haya (las salas siguen abiertas debajo, sin recargarse). */
@Composable
fun SettingsDialog(
    profile: Profile,
    onSave: (Profile) -> Unit,
    onClose: () -> Unit,
    server: (@Composable ColumnScope.() -> Unit)?,
    diagnostics: (@Composable ColumnScope.() -> Unit)? = null,
    network: (@Composable ColumnScope.() -> Unit)? = null,
    bridge: (@Composable ColumnScope.() -> Unit)? = null,
    shared: (@Composable ColumnScope.() -> Unit)? = null,
    nearby: (@Composable ColumnScope.() -> Unit)? = null,
    links: List<LinkItem>? = null,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SettingsScreen(profile, onSave, onClose, server, diagnostics, network, bridge, shared, nearby, links)
    }
}
