package io.github.verdux0.sendo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/**
 * «Cámara» del menú de adjuntar del chat: una foto con la cámara del sistema a la carpeta privada
 * (`filesDir/camara/`), expuesta con el FileProvider de la app. Si sale bien, [onPhoto] recibe su
 * Uri, que sigue el mismo camino que un archivo elegido en el selector. Si se cancela, el archivo
 * vacío se borra. Las fotos se quedan ahí: pueden estar compartidas por referencia.
 *
 * El manifiesto declara CAMERA (lector de QR), así que Android exige el permiso también para la
 * cámara del sistema: se pide antes y, si se niega, no se hace nada.
 */
@Composable
fun rememberCameraShot(onPhoto: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    val deliver by rememberUpdatedState(onPhoto)
    // Ruta de la foto en curso; sobrevive si Android recrea la actividad mientras está la cámara.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }

    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = pending?.let(::File)
        pending = null
        if (file == null) return@rememberLauncherForActivityResult
        if (ok && file.length() > 0) deliver(photoUri(context, file)) else file.delete()
    }

    fun shoot() {
        val file = newPhotoFile(context)
        pending = file.path
        runCatching { take.launch(photoUri(context, file)) }.onFailure {
            pending = null
            file.delete()
            Toast.makeText(context, R.string.chat_no_camera, Toast.LENGTH_SHORT).show()
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) shoot()
    }
    return {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) shoot() else ask.launch(Manifest.permission.CAMERA)
    }
}

private fun photoUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, context.packageName + ".archivos", file)

/** Un archivo nuevo en `filesDir/camara/`; si ya hay uno con el mismo segundo, con sufijo. */
private fun newPhotoFile(context: Context): File {
    val dir = File(context.filesDir, "camara").apply { mkdirs() }
    val name = cameraFileName()
    var file = File(dir, name)
    var n = 1
    while (file.exists()) file = File(dir, name.removeSuffix(".jpg") + "_" + n++ + ".jpg")
    return file
}
