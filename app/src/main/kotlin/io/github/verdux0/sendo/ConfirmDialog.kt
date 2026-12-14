package io.github.verdux0.sendo

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * Aviso flotante Sí / No (v2): unirse a una red, compartir el servidor, volver a compartir
 * archivos, confirmar un cambio de nombre o contraseña… Tocar fuera o «atrás» cuenta como No,
 * salvo que [dismissIsNo] sea false (entonces no hace nada).
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String?,
    onYes: () -> Unit,
    onNo: () -> Unit,
    yes: String = stringResource(R.string.yes),
    no: String = stringResource(R.string.no),
    dismissIsNo: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = { if (dismissIsNo) onNo() },
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = { Button(onClick = onYes) { Text(yes) } },
        dismissButton = { TextButton(onClick = onNo) { Text(no) } },
    )
}
