package io.github.verdux0.sendo

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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

/** «Red › Servidor Sendo»: el nombre visible del servidor, con copiar, compartir y ✓ (o Enter) dentro del campo. */
@Composable
fun ColumnScope.ServerNameEditor(name: String, onSave: (String) -> Unit) {
    var text by rememberSaveable(name) { mutableStateOf(name) }
    val clean = Names.cleanLine(text, Names.SERVER_MAX)
    val save = { if (clean != name) onSave(clean) }
    SubTitle(R.string.net_server_title)
    OutlinedTextField(
        value = text,
        onValueChange = { text = it.take(Names.SERVER_MAX) },
        label = { Text(stringResource(R.string.net_server_name)) },
        placeholder = { Text(stringResource(R.string.server_name_placeholder)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { save() }),
        trailingIcon = { EditActions(copyText = clean, onSave = save.takeIf { clean != name }) },
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * «Red › Wi-Fi»: nombre y contraseña, con copiar y compartir (o ✓ si hay cambios) dentro de cada
 * campo, y el ojo en la contraseña. [onSave] recibe los dos valores; quien llama decide si avisar
 * antes (Sí / No).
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
    val saveName = { onSave(current.copy(name = name)) }.takeIf {
        editable && name != current.name && problems.isEmpty()
    }
    val savePass = { onSave(current.copy(password = pass)) }.takeIf {
        editable && pass != current.password && problems.isEmpty()
    }

    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        readOnly = !editable,
        label = { Text(stringResource(R.string.network_name)) },
        singleLine = true,
        isError = editable && !nameOk,
        supportingText = if (editable && !nameOk) {
            { Text(stringResource(R.string.network_name_too_long)) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { saveName?.invoke() }),
        trailingIcon = { EditActions(copyText = name, onSave = saveName) },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = pass,
        onValueChange = { pass = it },
        readOnly = !editable,
        label = { Text(stringResource(R.string.network_password)) },
        placeholder = if (editable) {
            { Text(stringResource(R.string.network_password_placeholder)) }
        } else {
            null
        },
        singleLine = true,
        isError = editable && passProblem != null,
        // Solo los errores: nada de explicaciones bajo el campo.
        supportingText = if (editable && passProblem != null) {
            { Text(passwordProblemText(passProblem)) }
        } else {
            null
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { savePass?.invoke() }),
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EyeButton(visible, onToggle = { visible = !visible })
                EditActions(copyText = pass, secret = true, onSave = savePass)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    // Una nota corta solo cuando los campos no se pueden cambiar: si no, no se entiende por qué.
    val note = when (editing) {
        WifiEditing.EDITABLE -> null
        WifiEditing.SYSTEM_CHOOSES -> R.string.network_unsupported
        WifiEditing.ROUTER -> R.string.net_wifi_router
    }
    if (note != null) Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = SendoColors.Grey)
}

/** Un ojo dibujado: abierto si se ve la contraseña, tachado si no. */
@Composable
private fun EyeButton(visible: Boolean, onToggle: () -> Unit) {
    val label = stringResource(if (visible) R.string.hide else R.string.show)
    IconButton(onClick = onToggle, modifier = Modifier.semantics { contentDescription = label }) {
        val color = LocalContentColor.current
        Canvas(modifier = Modifier.size(22.dp)) {
            val w = size.width
            val stroke = Stroke(width = w * 0.08f)
            drawOval(color, Offset(w * 0.06f, w * 0.26f), Size(w * 0.88f, w * 0.48f), style = stroke)
            drawCircle(color, radius = w * 0.13f, center = Offset(w / 2, w / 2))
            if (!visible) drawLine(color, Offset(w * 0.12f, w * 0.88f), Offset(w * 0.88f, w * 0.12f), w * 0.08f)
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
internal fun SubTitle(text: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(text), style = MaterialTheme.typography.titleMedium, color = SendoColors.GreenLight)
    }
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
fun ColumnScope.HeirNetwork(ssid: String?) {
    if (ssid != null) Text(stringResource(R.string.diag_ssid, ssid), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.net_wifi_router), style = MaterialTheme.typography.bodySmall, color = SendoColors.Grey)
}

/**
 * Modo estación (v2, fase 4): si Android tiene a Sendo en el ahorro de batería, lo dice y ofrece
 * quitarlo (sin eso, algunos móviles cortan el servidor de noche).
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
}
