package io.github.verdux0.sendo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.verdux0.sendo.core.qr.QrReader
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Escáner de QR en vivo (1.4): la cámara trasera con Camera2 y ZXing, sin librerías nuevas. Lee
 * el brillo de cada fotograma y, al encontrar un QR, llama a [onResult] una sola vez. Nada se
 * guarda: los fotogramas se leen en memoria y se sueltan. Si la cámara falla, [onFallback] (la
 * foto con la cámara del sistema, como antes).
 */
@Composable
fun LiveQrScanner(title: String, onResult: (String) -> Unit, onFallback: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    val fallback by rememberUpdatedState(onFallback)
    var camera by remember { mutableStateOf<QrCamera?>(null) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SendoColors.Background)
                .safeDrawingPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = BigButton)) {
                    Text(stringResource(R.string.cancel))
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(PREVIEW_ASPECT)
                    .clip(RoundedCornerShape(18.dp))
                    .border(2.dp, SendoColors.Green, RoundedCornerShape(18.dp)),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        TextureView(ctx).also { view ->
                            camera = QrCamera(ctx, view, onFound = { result(it) }, onError = { fallback() })
                        }
                    },
                )
            }
            Text(stringResource(R.string.scan_hint), style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = onFallback, modifier = Modifier.fillMaxWidth().heightIn(min = BigButton)) {
                Text(stringResource(R.string.scan_photo_instead))
            }
        }
    }
    DisposableEffect(context) {
        onDispose {
            camera?.close()
            camera = null
        }
    }
}

/** La vista previa es 3:4 en vertical (fotogramas 4:3 de la cámara, girados). */
private const val PREVIEW_ASPECT = 3f / 4f

/** Cámara trasera, vista previa en [view] y lectura de QR en un hilo propio. */
private class QrCamera(
    private val context: Context,
    private val view: TextureView,
    private val onFound: (String) -> Unit,
    private val onError: () -> Unit,
) {
    private val thread = HandlerThread("sendo-qr").apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(context.mainLooper)
    private val done = AtomicBoolean(false)
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null

    init {
        if (view.isAvailable) {
            open()
        } else {
            view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = open()

                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean = true

                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        val manager = context.getSystemService(CameraManager::class.java) ?: return fail()
        val id = runCatching {
            manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.firstOrNull()
        }.getOrNull() ?: return fail()
        val size = runCatching { frameSize(manager, id) }.getOrNull() ?: return fail()
        reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2).apply {
            setOnImageAvailableListener({ r -> read(r) }, handler)
        }
        runCatching {
            manager.openCamera(
                id,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (done.get()) {
                            camera.close()
                            return
                        }
                        device = camera
                        start(camera, size)
                    }

                    override fun onDisconnected(camera: CameraDevice) = camera.close()

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        fail()
                    }
                },
                handler,
            )
        }.onFailure { fail() }
    }

    /** Fotogramas 4:3 de unos 1280 px: de sobra para un QR y ligeros de leer. */
    private fun frameSize(manager: CameraManager, id: String): Size {
        val map = manager.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        return sizes.filter { it.width * 3 == it.height * 4 && it.width <= MAX_WIDTH }.maxByOrNull { it.width }
            ?: sizes.minByOrNull { kotlin.math.abs(it.width - MAX_WIDTH) }
            ?: Size(640, 480)
    }

    @Suppress("DEPRECATION")
    private fun start(camera: CameraDevice, size: Size) {
        val texture = view.surfaceTexture ?: return fail()
        texture.setDefaultBufferSize(size.width, size.height)
        val preview = Surface(texture)
        val frames = reader?.surface ?: return fail()
        runCatching {
            camera.createCaptureSession(
                listOf(preview, frames),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (done.get()) return
                        session = s
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(preview)
                            addTarget(frames)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        }.build()
                        runCatching { s.setRepeatingRequest(request, null, handler) }.onFailure { fail() }
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) = fail()
                },
                handler,
            )
        }.onFailure { fail() }
    }

    private fun read(r: ImageReader) {
        val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        try {
            if (done.get()) return
            val plane = image.planes[0]
            val buffer = plane.buffer
            val luma = ByteArray(buffer.remaining()).also { buffer.get(it) }
            val text = runCatching {
                QrReader.decodeLuminance(luma, plane.rowStride, image.width, image.height)
            }.getOrNull()
            if (text != null && done.compareAndSet(false, true)) main.post { onFound(text) }
        } finally {
            image.close()
        }
    }

    private fun fail() {
        if (done.compareAndSet(false, true)) main.post { onError() }
    }

    fun close() {
        done.set(true)
        handler.post {
            runCatching { session?.close() }
            runCatching { device?.close() }
            runCatching { reader?.close() }
            session = null
            device = null
            reader = null
            thread.quitSafely()
        }
    }

    private companion object {
        const val MAX_WIDTH = 1280
    }
}
