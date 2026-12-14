package io.github.verdux0.sendo

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.verdux0.sendo.core.chat.Names
import io.github.verdux0.sendo.core.data.NetworkSettings
import io.github.verdux0.sendo.core.network.CredentialProblem
import io.github.verdux0.sendo.core.network.HotspotCredentialRules

/*
 * Bloques de Ajustes de la v2 (fase 3): «Red» (el servidor Sendo y, aparte, la Wi-Fi), «Señal» y
 * «Mis archivos compartidos». El nombre del servidor es lo que ven los demás en las salas; el nombre
 * y la contraseña de la Wi-Fi son de la red, y solo se cambian si la ha creado Sendo y Android lo deja.
 */

/** Qué se puede hacer con la Wi-Fi en «Red». */
enum class WifiEditing {
    /** Red propia en Android 17 o superior: se pueden cambiar. */
    EDITABLE,

    /** Red propia en una versión anterior: los elige Android. */
    SYSTEM_CHOOSES,

    /** Wi-Fi de un router: Sendo no puede tocarla. */
    ROUTER,
}

/**
 * «Red › Servidor Sendo»: el nombre visible del servidor, con guardar (o Enter) y, con el servidor
 * en marcha, su dirección opcional [localAddress] (`http://nombre.local:puerto`).
 */
@Composable
fun ColumnScope.ServerNameEditor(name: String, localAddress: String? = null, onSave: (String) -> Unit) {
    var text by rememberSaveable(name) { mutableStateOf(name) }
    val clean = Names.cleanLine(text, Names.SERVER_MAX)
    val save = { if (clean != name) onSave(clean) }
    SubTitle(R.string.net_server_title)
    OutlinedTextField(
        value = text,
        onValueChange = { text = it.take(Names.SERVER_MAX) },
        label = { Text(stringResource(R.string.net_server_name)) },
        placeholder = { Text(stringResource(R.string.server_name_placeholder)) },
        supportingText = { Text(stringResource(R.string.net_server_name_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { save() }),
        modifier = Modifier.fillMaxWidth(),
    )
    FieldButtons(copyText = clean, onSave = save.takeIf { clean != name })
    if (localAddress != null) {
        Text(stringResource(R.string.net_local_title), style = MaterialTheme.typography.titleSmall)
        Text(localAddress, style = MaterialTheme.typography.bodyLarge, color = SendoColors.GreenLight)
        // Android lo resuelve desde la 12; en esta versión, el propio móvil no (que no lo parezca).
        val note = if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.S
        ) {
            R.string.net_local_hint
        } else {
            R.string.net_local_old
        }
        Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = SendoColors.Grey)
        FieldButtons(copyText = localAddress, onSave = null)
    }
}

/**
 * «Red › Wi-Fi»: nombre y contraseña, cada uno con copiar, compartir y guardar (y el ojo en la
 * contraseña). [onSave] recibe los dos valores; quien llama decide si avisar antes (Sí / No).
 */
@Composable
fun ColumnScope.WifiEditor(current: NetworkSettings, editing: WifiEditing, onSave: (NetworkSettings) -> Unit) {
    HorizontalDivider()
    SubTitle(R.string.net_wifi_title)
    val editable = editing == WifiEditing.EDITABLE
    var name by rememberSaveable(current.name) { mutableStateOf(current.name) }
    var pass by rememberSaveable(current.password) { mutableStateOf(current.password) }
    var visible by rememberSaveable { mutableStateOf(false) }
    val problems = remember(name, pass) { HotspotCredentialRules.problems(name, pass) }
    val nameOk = CredentialProblem.SSID_TOO_LONG !in problems
    val passProblem = problems.firstOrNull { it != CredentialProblem.SSID_TOO_LONG }

    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        readOnly = !editable,
        label = { Text(stringResource(R.string.network_name)) },
        singleLine = true,
        isError = editable && !nameOk,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            if (editable &&
                problems.isEmpty()
            ) {
                onSave(current.copy(name = name))
            }
        }),
        modifier = Modifier.fillMaxWidth(),
    )
    FieldButtons(
        copyText = name,
        onSave = if (editable && name != current.name && problems.isEmpty()) {
            { onSave(current.copy(name = name)) }
        } else {
            null
        },
    )
    OutlinedTextField(
        value = pass,
        onValueChange = { pass = it },
        readOnly = !editable,
        label = { Text(stringResource(R.string.network_password)) },
        singleLine = true,
        isError = editable && passProblem != null,
        supportingText = if (editable) {
            { Text(passProblem?.let { passwordProblemText(it) } ?: stringResource(R.string.network_hint)) }
        } else {
            null
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            if (editable &&
                problems.isEmpty()
            ) {
                onSave(current.copy(password = pass))
            }
        }),
        trailingIcon = { EyeButton(visible, onToggle = { visible = !visible }) },
        modifier = Modifier.fillMaxWidth(),
    )
    FieldButtons(
        copyText = pass,
        secret = true,
        onSave = if (editable && pass != current.password && problems.isEmpty()) {
            { onSave(current.copy(password = pass)) }
        } else {
            null
        },
    )
    val note = when (editing) {
        WifiEditing.EDITABLE -> null
        WifiEditing.SYSTEM_CHOOSES -> R.string.network_unsupported
        WifiEditing.ROUTER -> R.string.net_wifi_router
    }
    if (note != null) Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = SendoColors.Grey)
}

/** «Copiar», «Compartir» y, si hay algo que guardar, «Guardar», en pequeño bajo un campo. */
@Composable
private fun FieldButtons(copyText: String, secret: Boolean = false, onSave: (() -> Unit)?) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        TextButton(
            onClick = { copy(context, copyText, secret) },
            enabled = copyText.isNotEmpty(),
            modifier = Modifier.heightIn(min = BigButton),
        ) { Text(stringResource(R.string.copy)) }
        TextButton(
            onClick = { share(context, copyText) },
            enabled = copyText.isNotEmpty(),
            modifier = Modifier.heightIn(min = BigButton),
        ) { Text(stringResource(R.string.share)) }
        if (onSave != null) {
            OutlinedButton(onClick = onSave, modifier = Modifier.heightIn(min = BigButton)) {
                Text(stringResource(R.string.save_small), color = SendoColors.GreenLight)
            }
        }
    }
}

/** Un ojo dibujado: abierto si se ve la contraseña, tachado si no. */
@Composable
private fun EyeButton(visible: Boolean, onToggle: () -> Unit) {
    val label = stringResource(if (visible) R.string.hide else R.string.show)
    TextButton(onClick = onToggle, modifier = Modifier.size(BigButton).semantics { contentDescription = label }) {
        val color = MaterialTheme.colorScheme.onSurface
        Canvas(modifier = Modifier.size(24.dp)) {
            val w = size.width
            val stroke = Stroke(width = w * 0.08f)
            drawOval(color, Offset(w * 0.06f, w * 0.26f), Size(w * 0.88f, w * 0.48f), style = stroke)
            drawCircle(color, radius = w * 0.13f, center = Offset(w / 2, w / 2))
            if (!visible) drawLine(color, Offset(w * 0.12f, w * 0.88f), Offset(w * 0.88f, w * 0.12f), w * 0.08f)
        }
    }
}

/** Icono propio de «Señal»: un punto y tres arcos. */
@Composable
fun SignalIcon(color: Color = SendoColors.Green) {
    Canvas(modifier = Modifier.size(26.dp)) {
        val w = size.width
        val center = Offset(w * 0.5f, w * 0.85f)
        drawCircle(color, radius = w * 0.08f, center = center)
        listOf(0.28f, 0.5f, 0.72f).forEach { r ->
            val radius = w * r
            drawArc(
                color = color,
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = w * 0.08f),
            )
        }
    }
}

/** «Mis archivos compartidos» (visitante): cuántos, por dónde van y «Dejar de compartir». */
@Composable
fun ColumnScope.SharedRefsContent(active: ActiveReferences, onStop: () -> Unit) {
    val state = active.state
    Text(
        LocalContext.current.resources.getQuantityString(R.plurals.refs_sharing, state.files, state.files),
        style = MaterialTheme.typography.titleSmall,
    )
    Text(
        stringResource(
            when {
                !state.connected -> R.string.refs_offline
                state.direct -> R.string.refs_direct
                else -> R.string.refs_via_server
            },
        ),
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
        Text(stringResource(R.string.refs_stop))
    }
}

@Composable
private fun SubTitle(text: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(text), style = MaterialTheme.typography.titleMedium, color = SendoColors.GreenLight)
    }
}

@Composable
private fun passwordProblemText(problem: CredentialProblem): String = when (problem) {
    CredentialProblem.PASS_TOO_SHORT -> stringResource(R.string.network_password_short, HotspotCredentialRules.MIN_PASS)
    CredentialProblem.PASS_TOO_LONG -> stringResource(R.string.network_password_long, HotspotCredentialRules.MAX_PASS)
    CredentialProblem.PASS_WEAK -> stringResource(R.string.network_password_weak)
    else -> stringResource(R.string.network_password_ascii)
}

private fun copy(context: Context, text: String, secret: Boolean) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("Sendo", text)
    // La contraseña no se enseña en la vista previa del portapapeles (Android 13+).
    if (secret && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
    // Android 13+ ya avisa al copiar; antes, un aviso corto.
    if (Build.VERSION.SDK_INT <
        Build.VERSION_CODES.TIRAMISU
    ) {
        Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
    }
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Tras un relevo (v2): de quién es el servidor que se sirve; sus ajustes no se cambian aquí. */
@Composable
fun HeirNote(owner: String) {
    Text(stringResource(R.string.heir_note, owner), style = MaterialTheme.typography.bodyMedium)
}

/** «Servidor» tras un relevo: solo la nota y «Detener» (pasa el servidor al siguiente). */
@Composable
fun ColumnScope.HeirSettings(owner: String, onStop: () -> Unit) {
    HeirNote(owner)
    OutlinedButton(
        onClick = onStop,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
    ) {
        Text(stringResource(R.string.stop_server), color = MaterialTheme.colorScheme.error)
    }
}

/** «Red» tras un relevo: solo lectura (es la Wi-Fi de un router y el nombre es del dueño). */
@Composable
fun ColumnScope.HeirNetwork(ssid: String?, localAddress: String?) {
    if (localAddress != null) {
        Text(stringResource(R.string.net_local_title), style = MaterialTheme.typography.titleSmall)
        Text(localAddress, style = MaterialTheme.typography.bodyLarge, color = SendoColors.GreenLight)
        FieldButtons(copyText = localAddress, onSave = null)
    }
    if (ssid != null) Text(stringResource(R.string.diag_ssid, ssid), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.net_wifi_router), style = MaterialTheme.typography.bodySmall, color = SendoColors.Grey)
}

/**
 * Modo estación (v2, fase 4): si Android tiene a Sendo en el ahorro de batería, lo dice y ofrece
 * quitarlo (sin eso, algunos móviles cortan el servidor de noche). En Android 14 o superior avisa
 * de que, con la pantalla apagada, la Wi-Fi ahorra energía y responde algo más lento.
 */
@Composable
fun StationBattery() {
    val context = LocalContext.current
    val power = remember { context.getSystemService(PowerManager::class.java) }
    fun free() = power?.isIgnoringBatteryOptimizations(context.packageName) != false
    var exempt by remember { mutableStateOf(free()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { exempt = free() }
    if (exempt) {
        Text(
            stringResource(R.string.station_battery_ok),
            style = MaterialTheme.typography.bodySmall,
            color = SendoColors.GreenLight,
        )
    } else {
        Text(stringResource(R.string.station_battery_limited), style = MaterialTheme.typography.bodySmall)
        OutlinedButton(
            onClick = {
                @SuppressLint("BatteryLife")
                val direct =
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + context.packageName),
                    )
                val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                runCatching { ask.launch(direct) }.recoverCatching { ask.launch(list) }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
        ) {
            Text(stringResource(R.string.station_battery_fix))
        }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        Text(
            stringResource(R.string.station_screen_off),
            style = MaterialTheme.typography.bodySmall,
            color = SendoColors.Grey,
        )
    }
}
