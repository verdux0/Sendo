package io.github.verdux0.sendo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/**
 * Resultado del último «Diagnosticar señal» (v2). Se guarda en la app mientras está abierta, para
 * enseñarlo al volver a Ajustes sin repetir la prueba.
 */
data class SignalDiagnosis(val signal: SignalInfo?, val antenna: AntennaCheck)

/**
 * Bloque «Diagnóstico» de Ajustes (v2): el botón «Diagnosticar señal» y, al lado, el último
 * resultado si ya se hizo. Debajo, lo que admite el móvil para enlazar redes.
 */
@Composable
fun ColumnScope.DiagnosticsContent(
    diagnosis: SignalDiagnosis?,
    running: Boolean,
    bridge: BridgeCaps,
    onDiagnose: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onDiagnose, enabled = !running, modifier = Modifier.heightIn(min = BigButton)) {
            Text(stringResource(if (diagnosis == null) R.string.diag_signal else R.string.diag_again))
        }
        Text(
            when {
                running -> stringResource(R.string.antenna_checking)
                diagnosis == null -> stringResource(R.string.diag_not_yet)
                else -> signalSummary(diagnosis.signal)
            },
            style = MaterialTheme.typography.titleSmall,
            color = if ((diagnosis?.signal?.level ?: 0) >= 3 && !running) SendoColors.GreenLight else SendoColors.White,
            modifier = Modifier.weight(1f),
        )
    }
    if (diagnosis != null && !running && diagnosis.signal != null) {
        val antenna = when (val a = diagnosis.antenna) {
            AntennaCheck.Idle, AntennaCheck.Checking -> null
            AntennaCheck.NoPermission -> stringResource(R.string.antenna_denied)
            AntennaCheck.Best -> stringResource(R.string.antenna_best)
            is AntennaCheck.Better -> stringResource(R.string.antenna_found, a.found.rssi, a.found.current)
        }
        if (antenna != null) {
            Text(
                antenna,
                style = MaterialTheme.typography.bodySmall,
                color = if (diagnosis.antenna is AntennaCheck.Better) SendoColors.Green else SendoColors.Grey,
            )
        }
    }
    Text(stringResource(R.string.diag_speed), style = MaterialTheme.typography.bodySmall, color = SendoColors.Grey)
    BridgeCapsList(bridge)
}

@Composable
private fun signalSummary(signal: SignalInfo?): String {
    if (signal == null) return stringResource(R.string.signal_none)
    val names = listOf(R.string.signal_0, R.string.signal_1, R.string.signal_2, R.string.signal_3, R.string.signal_4)
    val level = stringResource(names[signal.level.coerceIn(0, names.lastIndex)])
    return stringResource(R.string.signal_line, level, signal.rssi)
}

/** Qué admite este móvil para enlazar dos redes (C5-07). Plegado: es para curiosos. */
@Composable
private fun BridgeCapsList(caps: BridgeCaps) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, modifier = Modifier.heightIn(min = BigButton)) {
        Text(stringResource(if (open) R.string.bridge_hide else R.string.bridge_show))
    }
    if (!open) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.bridge_title), style = MaterialTheme.typography.titleSmall)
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
