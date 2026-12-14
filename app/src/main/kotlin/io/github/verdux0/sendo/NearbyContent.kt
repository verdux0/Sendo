package io.github.verdux0.sendo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.verdux0.sendo.core.qr.JoinTarget
import kotlinx.coroutines.flow.Flow

/** La Wi-Fi para visitar [server], si la dio (solo si admite visitantes). */
fun NearbyServer.wifi(): JoinTarget.Wifi? = info.wifiQr?.let { JoinTarget.parse(it) as? JoinTarget.Wifi }

/**
 * Servidores cercanos por Bluetooth (v2, fase 5a). Busca mientras se ve; si faltan permisos,
 * un botón los pide. [onVisit] solo se ofrece en los que admiten visitantes.
 */
@Composable
fun ColumnScope.NearbyContent(
    supported: Boolean,
    servers: () -> Flow<List<NearbyServer>>,
    onVisit: (NearbyServer) -> Unit,
) {
    if (!supported) {
        Text(stringResource(R.string.nearby_unsupported), style = MaterialTheme.typography.bodySmall)
        return
    }
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(BridgePermissions.missing(context).isEmpty()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = BridgePermissions.missing(context).isEmpty()
    }
    if (!allowed) {
        Text(stringResource(R.string.nearby_permission), style = MaterialTheme.typography.bodySmall)
        OutlinedButton(
            onClick = { ask.launch(BridgePermissions.missing(context)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
        ) {
            Text(stringResource(R.string.nearby_search))
        }
        return
    }
    val flow = remember { servers() }
    val list by flow.collectAsState(initial = emptyList())
    if (list.isEmpty()) {
        Text(
            stringResource(R.string.nearby_searching),
            style = MaterialTheme.typography.bodySmall,
            color = SendoColors.Green,
        )
    }
    list.forEach { server -> NearbyCard(server, onVisit) }
}

@Composable
private fun NearbyCard(server: NearbyServer, onVisit: (NearbyServer) -> Unit) {
    val info = server.info
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(info.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    stringResource(if (server.rssi >= NEAR_DBM) R.string.nearby_close else R.string.nearby_far),
                    style = MaterialTheme.typography.bodySmall,
                    color = SendoColors.Grey,
                )
            }
            Text(
                pluralStringResource(R.plurals.nearby_people, info.people, info.people),
                style = MaterialTheme.typography.bodySmall,
            )
            when {
                !info.visitors -> Text(
                    stringResource(R.string.nearby_closed),
                    style = MaterialTheme.typography.bodySmall,
                )

                server.wifi() != null -> Button(
                    onClick = { onVisit(server) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = BigButton),
                ) {
                    Text(stringResource(R.string.nearby_visit))
                }

                // Admite visitas, pero es la Wi-Fi de un router cuya contraseña el dueño no dio.
                else -> Text(
                    stringResource(R.string.nearby_manual, info.ssid ?: "?"),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** Ajustes › Servidor: la casilla de visitantes; al activarla pide los permisos de Bluetooth. */
@Composable
fun VisitorsRow(allowed: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onChange(true) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.visitors), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.visitors_hint), style = MaterialTheme.typography.bodySmall)
        }
        androidx.compose.material3.Checkbox(
            checked = allowed,
            onCheckedChange = { on ->
                val missing = BridgePermissions.missing(context)
                if (on && missing.isNotEmpty()) ask.launch(missing) else onChange(on)
            },
        )
    }
}

/** A partir de esta intensidad (dBm) se dice «cerca». */
private const val NEAR_DBM = -70
