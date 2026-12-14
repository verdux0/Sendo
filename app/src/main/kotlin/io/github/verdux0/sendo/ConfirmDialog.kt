package io.github.verdux0.sendo

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * Aviso flotante Sí / No (v2): unirse a una red, compartir el servidor, volver a compartir
 * archivos, confirmar un cambio de nombre o contraseña… Tocar fuera o «atrás» cuenta como No.
 */
@Composable
fun ConfirmDialog(title: String, text: String?, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = { Button(onClick = onYes) { Text(stringResource(R.string.yes)) } },
        dismissButton = { TextButton(onClick = onNo) { Text(stringResource(R.string.no)) } },
    )
}
