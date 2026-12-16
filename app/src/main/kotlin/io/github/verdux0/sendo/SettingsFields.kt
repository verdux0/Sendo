package io.github.verdux0.sendo

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.graphics.toColorInt
import io.github.verdux0.sendo.core.chat.Names
import io.github.verdux0.sendo.core.session.SessionState

/*
 * Piezas de los campos de Ajustes (v2): iconos dibujados dentro de los campos (copiar, compartir,
 * QR, guardar), el cuadro «Enlaces», el círculo de color del nombre con su cápsula de colores y los
 * iconos de las secciones.
 */

/**
 * Un enlace del cuadro «Enlaces»: [shown] en el campo, [copy] al portapapeles (sensible si [secret])
 * y [qr] en su código.
 */
data class LinkItem(
    val label: String,
    val shown: String,
    val copy: String,
    val qr: String?,
    val secret: Boolean = false,
)

/** Los enlaces del servidor en marcha: dirección local, enlace con la IP y Wi-Fi (si hay QR de red). */
@Composable
internal fun sharingLinks(state: SessionState.Sharing): List<LinkItem> {
    val links = mutableListOf<LinkItem>()
    state.localAddress?.let { links += LinkItem(stringResource(R.string.link_local), it, it, it) }
    links += LinkItem(stringResource(R.string.link_main), state.linkQr, state.linkQr, state.linkQr)
    // La Wi-Fi siempre que se sepa su nombre. En el campo y en el QR grande solo se ve el nombre;
    // copiar da la contraseña (lo que se teclea a mano). Sin contraseña conocida (la Wi-Fi de un
    // router que Sendo no guarda) no hay QR de red: se copia el nombre.
    val ssid = state.knownWifi?.ssid ?: state.net.ssid
    if (!ssid.isNullOrBlank()) {
        val pass = (state.knownWifi?.passphrase ?: state.net.passphrase)?.takeIf { it.isNotEmpty() }
        links += LinkItem(stringResource(R.string.link_wifi), ssid, pass ?: ssid, state.wifiQr, secret = pass != null)
    }
    return links
}

/** Dibujos de los iconos de los campos. */
internal enum class Glyph { COPY, SHARE, QR, CHECK, BACK, NEXT }

/** Botón de icono (48 dp de toque) con su descripción para el lector de pantalla y sin texto. */
@Composable
internal fun FieldIcon(glyph: Glyph, label: String, onClick: () -> Unit, enabled: Boolean = true, tint: Color? = null) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.semantics { contentDescription = label }) {
        GlyphCanvas(glyph, tint ?: LocalContentColor.current)
    }
}

@Composable
internal fun GlyphCanvas(glyph: Glyph, color: Color, modifier: Modifier = Modifier, side: Dp = 22.dp) {
    Canvas(modifier = modifier.size(side)) {
        when (glyph) {
            Glyph.COPY -> drawCopy(color)
            Glyph.SHARE -> drawShare(color)
            Glyph.QR -> drawQrGlyph(color)
            Glyph.CHECK -> drawPolyline(color, listOf(0.16f to 0.52f, 0.40f to 0.76f, 0.86f to 0.26f))
            Glyph.BACK -> drawPolyline(color, listOf(0.62f to 0.16f, 0.30f to 0.5f, 0.62f to 0.84f))
            Glyph.NEXT -> drawPolyline(color, listOf(0.38f to 0.16f, 0.70f to 0.5f, 0.38f to 0.84f))
        }
    }
}

private fun DrawScope.drawPolyline(color: Color, points: List<Pair<Float, Float>>) {
    val w = size.width
    val path = Path().apply {
        points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * w, y * w) else lineTo(x * w, y * w) }
    }
    drawPath(path, color, style = Stroke(width = w * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Dos hojas: la de delante entera y, de la de atrás, solo el borde que asoma. */
private fun DrawScope.drawCopy(color: Color) {
    val w = size.width
    val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawRoundRect(color, Offset(w * 0.34f, w * 0.30f), Size(w * 0.52f, w * 0.60f), CornerRadius(w * 0.08f), stroke)
    val back = Path().apply {
        moveTo(w * 0.16f, w * 0.70f)
        lineTo(w * 0.16f, w * 0.14f)
        lineTo(w * 0.64f, w * 0.14f)
    }
    drawPath(back, color, style = stroke)
}

/** Tres nodos unidos. */
private fun DrawScope.drawShare(color: Color) {
    val w = size.width
    val a = Offset(w * 0.74f, w * 0.20f)
    val b = Offset(w * 0.26f, w * 0.50f)
    val c = Offset(w * 0.74f, w * 0.80f)
    drawLine(color, b, a, w * 0.08f)
    drawLine(color, b, c, w * 0.08f)
    listOf(a, b, c).forEach { drawCircle(color, radius = w * 0.13f, center = it) }
}

/** Tres esquinas de QR y unos puntos. */
internal fun DrawScope.drawQrGlyph(color: Color) {
    val cell = size.width / 7f
    fun finder(x: Float, y: Float) {
        drawRect(color, Offset(x, y), Size(cell * 3, cell * 3), style = Stroke(cell * 0.8f))
        drawRect(color, Offset(x + cell, y + cell), Size(cell, cell))
    }
    finder(0f, 0f)
    finder(cell * 4, 0f)
    finder(0f, cell * 4)
    drawRect(color, Offset(cell * 4, cell * 4), Size(cell, cell))
    drawRect(color, Offset(cell * 6, cell * 5), Size(cell, cell))
    drawRect(color, Offset(cell * 5, cell * 6), Size(cell, cell))
}

/**
 * Iconos dentro de un campo editable: copiar y, a su lado, compartir; mientras hay cambios que
 * guardar, compartir deja su sitio al ✓ (así nunca hay más de dos, o tres con el ojo).
 */
@Composable
internal fun EditActions(copyText: String, secret: Boolean = false, onSave: (() -> Unit)?) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        FieldIcon(Glyph.COPY, stringResource(R.string.copy), {
            copyText(context, copyText, secret)
        }, copyText.isNotEmpty())
        if (onSave != null) {
            FieldIcon(Glyph.CHECK, stringResource(R.string.settings_save), onSave, tint = SendoColors.Green)
        } else {
            FieldIcon(Glyph.SHARE, stringResource(R.string.share), {
                shareText(context, copyText)
            }, copyText.isNotEmpty())
        }
    }
}

/** Cuadro especial «Enlaces», arriba del todo en Ajustes: cada enlace con copiar y QR dentro del campo. */
@Composable
internal fun LinksCard(links: List<LinkItem>) {
    val context = LocalContext.current
    var qrOf by rememberSaveable { mutableIntStateOf(-1) }
    Card(border = BorderStroke(1.dp, SendoColors.Green), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.settings_links),
                style = MaterialTheme.typography.titleLarge,
                color = SendoColors.Green,
            )
            links.forEachIndexed { i, link ->
                OutlinedTextField(
                    value = link.shown,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(link.label) },
                    singleLine = true,
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FieldIcon(
                                Glyph.COPY,
                                stringResource(if (link.secret) R.string.copy_password else R.string.copy),
                                { copyText(context, link.copy, link.secret) },
                            )
                            if (link.qr != null) FieldIcon(Glyph.QR, stringResource(R.string.qr_field), { qrOf = i })
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    links.getOrNull(qrOf)?.let { LinkQrDialog(it, onClose = { qrOf = -1 }) }
}

/** El QR grande de un enlace, con el brillo al máximo; copiar y, si no es secreto, compartir. */
@Composable
private fun LinkQrDialog(link: LinkItem, onClose: () -> Unit) {
    val context = LocalContext.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MaxBrightness()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(link.label, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = BigButton)) {
                    Text(stringResource(R.string.qr_close))
                }
            }
            link.qr?.let { FramedQr(text = it, size = 260.dp) }
            SelectionContainer {
                Text(link.shown, style = MaterialTheme.typography.titleMedium, color = SendoColors.GreenLight)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                FieldIcon(
                    Glyph.COPY,
                    stringResource(if (link.secret) R.string.copy_password else R.string.copy),
                    { copyText(context, link.copy, link.secret) },
                )
                if (!link.secret) {
                    FieldIcon(Glyph.SHARE, stringResource(R.string.share), { shareText(context, link.copy) })
                }
            }
        }
    }
}

/**
 * El círculo del color del nombre (dentro del campo del nickname). Al pulsarlo se despliega debajo,
 * en vertical, una cápsula verde con un círculo por color, como el menú del chat; se cierra al
 * elegir o al tocar fuera.
 */
@Composable
internal fun ColorDotPicker(selected: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.settings_color)
    IconButton(onClick = { open = !open }, modifier = Modifier.semantics { contentDescription = label }) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(hexColor(selected))
                .border(2.dp, SendoColors.White, CircleShape),
        )
        // La cápsula sigue montada mientras se recoge, para que la salida también se anime.
        val shown = remember { MutableTransitionState(false) }.apply { targetState = open }
        if (shown.currentState || shown.targetState) {
            val gap = with(LocalDensity.current) { (PILL_WIDTH + 4.dp).roundToPx() }
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, gap),
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                AnimatedVisibility(
                    visibleState = shown,
                    enter = fadeIn(tween(PILL_MS)) + expandVertically(tween(PILL_MS), expandFrom = Alignment.Top),
                    exit = fadeOut(tween(PILL_OUT_MS)) +
                        shrinkVertically(tween(PILL_OUT_MS), shrinkTowards = Alignment.Top),
                ) {
                    ColorPill(selected) {
                        open = false
                        onPick(it)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorPill(selected: String, onPick: (String) -> Unit) {
    Column(
        modifier = Modifier
            .width(PILL_WIDTH)
            .heightIn(max = 320.dp)
            .clip(RoundedCornerShape(50))
            .background(SendoColors.Green)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Names.COLORS.forEach { hex ->
            val chosen = hex == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(PILL_WIDTH, 44.dp)
                    .clickable(role = Role.Button) { onPick(hex) }
                    .semantics { contentDescription = hex },
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(hexColor(hex))
                        .border(if (chosen) 3.dp else 1.dp, SendoColors.OnGreen, CircleShape),
                )
            }
        }
    }
}

private val PILL_WIDTH = 48.dp
private const val PILL_MS = 160
private const val PILL_OUT_MS = 120

internal fun hexColor(hex: String): Color = Color(hex.toColorInt())

/** Icono de «Usuario»: una persona (cabeza y hombros). */
@Composable
fun PersonIcon(color: Color = SendoColors.Green) {
    Canvas(modifier = Modifier.size(26.dp)) {
        val w = size.width
        val stroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
        drawCircle(color, radius = w * 0.17f, center = Offset(w * 0.5f, w * 0.32f), style = stroke)
        drawArc(color, 180f, 180f, false, Offset(w * 0.18f, w * 0.6f), Size(w * 0.64f, w * 0.64f), style = stroke)
    }
}

/** Icono de «Red»: señal (un punto y tres arcos hacia arriba). */
@Composable
fun SignalIcon(color: Color = SendoColors.Green) {
    Canvas(modifier = Modifier.size(26.dp)) {
        val w = size.width
        val center = Offset(w * 0.5f, w * 0.85f)
        drawCircle(color, radius = w * 0.08f, center = center)
        val stroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
        listOf(0.28f, 0.5f, 0.72f).forEach { r ->
            val radius = w * r
            drawArc(
                color,
                225f,
                90f,
                false,
                Offset(center.x - radius, center.y - radius),
                Size(radius * 2, radius * 2),
                style = stroke,
            )
        }
    }
}

/** Icono de «Servidor»: una antena (mástil con patas, punto arriba y ondas a los dos lados). */
@Composable
fun AntennaIcon(color: Color = SendoColors.Green) {
    Canvas(modifier = Modifier.size(26.dp)) {
        val w = size.width
        val top = Offset(w * 0.5f, w * 0.32f)
        val line = w * 0.08f
        drawLine(color, top, Offset(w * 0.5f, w * 0.95f), line)
        drawLine(color, Offset(w * 0.5f, w * 0.6f), Offset(w * 0.3f, w * 0.95f), line)
        drawLine(color, Offset(w * 0.5f, w * 0.6f), Offset(w * 0.7f, w * 0.95f), line)
        drawCircle(color, radius = w * 0.08f, center = top)
        val stroke = Stroke(width = line, cap = StrokeCap.Round)
        listOf(0.18f, 0.3f).forEach { r ->
            val radius = w * r
            val topLeft = Offset(top.x - radius, top.y - radius)
            val box = Size(radius * 2, radius * 2)
            drawArc(color, 140f, 80f, false, topLeft, box, style = stroke)
            drawArc(color, -40f, 80f, false, topLeft, box, style = stroke)
        }
    }
}

/** Icono del «Puente entre redes»: tres nodos (arriba a los lados y abajo en el centro) unidos en diagonal. */
@Composable
fun NodesIcon(color: Color = SendoColors.Green) {
    Canvas(modifier = Modifier.size(26.dp)) {
        val w = size.width
        val left = Offset(w * 0.2f, w * 0.24f)
        val right = Offset(w * 0.8f, w * 0.24f)
        val bottom = Offset(w * 0.5f, w * 0.78f)
        val line = w * 0.08f
        drawLine(color, left, bottom, line)
        drawLine(color, right, bottom, line)
        drawLine(color, left, right, line)
        listOf(left, right, bottom).forEach { drawCircle(color, radius = w * 0.14f, center = it) }
    }
}

internal fun copyText(context: Context, text: String, secret: Boolean) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("Sendo", text)
    // La contraseña no se enseña en la vista previa del portapapeles (Android 13+).
    if (secret && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
    // Android 13+ ya avisa al copiar; antes, un aviso corto.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
    }
}

internal fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
