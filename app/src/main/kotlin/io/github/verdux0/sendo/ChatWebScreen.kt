package io.github.verdux0.sendo

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.verdux0.sendo.core.network.DiscoveryRules

/**
 * El selector de archivos del sistema, directo y con selección múltiple si la página la pide (v2).
 * `params.createIntent()` abría antes el menú genérico de «elegir contenido».
 */
internal fun openDocuments(params: WebChromeClient.FileChooserParams): Intent =
    Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
        val mimes = params.acceptTypes.orEmpty().map { it.trim() }.filter { '/' in it }
        if (mimes.isNotEmpty()) putExtra(Intent.EXTRA_MIME_TYPES, mimes.toTypedArray())
        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
    }

/** Todos los archivos que devuelve un selector: uno en `data` o varios en `clipData`. */
internal fun pickedUris(data: Intent?): Array<Uri>? {
    if (data == null) return null
    val clip = data.clipData
    val many = if (clip == null) emptyList() else (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
    val all = (many + listOfNotNull(data.data)).distinct()
    return all.takeIf { it.isNotEmpty() }?.toTypedArray()
}

/**
 * El chat dentro de la app (C5-05): la misma página web que ve quien entra con el navegador, para
 * que la app sea su reflejo. Navega dentro del servidor de [url] y, desde la 1.6 (R7-03), a la
 * entrada de otros servidores Sendo de la red local; cualquier otro enlace se ignora, así la app
 * no abre nunca internet.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ChatWebScreen(
    url: String,
    onClose: (() -> Unit)?,
    title: String,
    /** La página no carga (servidor apagado o fuera de la red). */
    onLoadFailed: (() -> Unit)? = null,
    /**
     * «Subir archivos» de la galería dentro de la app (v2): la página llama a `SendoApp.share(sala)`
     * y la app comparte por referencia (o, en el servidor, sin copiar). Recibe la página principal
     * que se está viendo, la sala, el pase y qué elegir (fotos, audio, cámara o cualquiera).
     * Null: la página sube como en el navegador.
     */
    onShareFiles: ((pageUrl: String, room: String, pass: String?, kind: ShareKind) -> Unit)? = null,
    tools: @Composable RowScope.() -> Unit,
) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val origin = remember(url) { originOf(url) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var pendingFiles by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val shareFiles by rememberUpdatedState(onShareFiles)

    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        // FileChooserParams.parseResult solo lee un archivo: con varios, Android los manda en
        // ClipData y parseResult devolvía null, así que la página no recibía ninguno (v2).
        val picked = if (result.resultCode == Activity.RESULT_OK) pickedUris(result.data) else null
        pendingFiles?.onReceiveValue(picked)
        pendingFiles = null
    }

    // Sin «cerrar» (el anfitrión: las salas son su inicio), atrás deja la app en segundo plano.
    BackHandler {
        val view = web
        when {
            view != null && view.canGoBack() -> view.goBack()
            onClose != null -> onClose()
            else -> activity?.moveTaskToBack(true)
        }
    }
    // Si cambian el nickname, el color o la letra en Ajustes, la página entra de nuevo con ellos.
    var loaded by remember { mutableStateOf(url) }
    LaunchedEffect(url) {
        if (url != loaded) {
            loaded = url
            web?.loadUrl(url)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(SendoColors.Background).safeDrawingPadding()) {
        // Barra de la app (C5-23): a la izquierda volver o el nombre; a la derecha, las opciones.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onClose != null) {
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = BigButton)) {
                    Text(stringResource(R.string.chat_back))
                }
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            tools()
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(android.graphics.Color.rgb(7, 8, 7))
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.setGeolocationEnabled(false)
                    settings.setSupportMultipleWindows(false)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val target = request.url.toString()
                            val here = view.url?.let(::originOf) ?: origin
                            return originOf(target) != here && !DiscoveryRules.isServerLink(target)
                        }

                        // En vez de la página de error de Android, se avisa y se vuelve atrás.
                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame) onLoadFailed?.invoke()
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onShowFileChooser(
                            webView: WebView,
                            callback: ValueCallback<Array<Uri>>,
                            params: FileChooserParams,
                        ): Boolean {
                            pendingFiles?.onReceiveValue(null)
                            pendingFiles = callback
                            return runCatching { chooser.launch(openDocuments(params)) }
                                .onFailure {
                                    pendingFiles = null
                                    callback.onReceiveValue(null)
                                }.isSuccess
                        }
                    }
                    if (onShareFiles != null) {
                        addJavascriptInterface(
                            object {
                                /** Páginas de antes de la v2.0: sin pase. */
                                @JavascriptInterface
                                fun share(room: String?) = share(room, null)

                                /** Con la clave del pase del chat, para que lo compartido sea de ese pase. */
                                @JavascriptInterface
                                fun share(room: String?, pass: String?) = share(room, pass, null)

                                /**
                                 * Menú de adjuntar: [kind] es "image", "audio", "camera" o "any"
                                 * (lo demás cuenta como "any").
                                 */
                                @JavascriptInterface
                                fun share(room: String?, pass: String?, kind: String?) {
                                    val what = ShareKind.parse(kind)
                                    // Llega en otro hilo: la página y la app se tocan en el principal.
                                    post {
                                        val page = this@apply.url ?: return@post
                                        val key = pass?.takeIf { it.length in 4..128 }
                                        shareFiles?.invoke(page, room.orEmpty(), key, what)
                                    }
                                }
                            },
                            "SendoApp",
                        )
                    }
                    setDownloadListener { link, _, disposition, mime, _ ->
                        // Solo del servidor que se está viendo (puede ser otro de la red, R7-03).
                        val here = this@apply.url?.let(::originOf) ?: origin
                        if (originOf(link) == here) download(ctx, link, disposition, mime)
                    }
                    loadUrl(url)
                    web = this
                }
            },
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingFiles?.onReceiveValue(null)
            // Cargar una página vacía dispara «pagehide» en el chat: cierra su conexión en el acto
            // y quien sale deja de contar en la sala.
            web?.apply {
                loadUrl("about:blank")
                stopLoading()
                destroy()
            }
            web = null
        }
    }
}

/** «http://ip:puerto» de un enlace; dos enlaces con el mismo son del mismo servidor. */
private fun originOf(url: String): String? = runCatching {
    val uri = Uri.parse(url)
    val scheme = uri.scheme ?: return null
    val host = uri.host ?: return null
    "$scheme://$host:${uri.port}"
}.getOrNull()

/**
 * Descarga a la carpeta Descargas con el gestor del sistema (Android 10 o superior, sin permisos).
 * En versiones anteriores lo abre el navegador, que ya sabe guardarlo.
 */
private fun download(context: Context, link: String, disposition: String?, mime: String?) {
    val uri = Uri.parse(link)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        return
    }
    val name = URLUtil.guessFileName(link, disposition, mime)
    val request = DownloadManager.Request(uri)
        .setTitle(name)
        .setMimeType(mime)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
    val started = runCatching { context.getSystemService(DownloadManager::class.java)?.enqueue(request) }.isSuccess
    Toast.makeText(
        context,
        if (started) R.string.download_started else R.string.download_failed,
        Toast.LENGTH_SHORT,
    ).show()
}
