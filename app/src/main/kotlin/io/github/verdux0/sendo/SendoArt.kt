package io.github.verdux0.sendo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Espiral logarítmica: r = r0·e^(g·θ). Los puntos salen de [center] hacia fuera. */
fun spiralPath(center: Offset, r0: Float, growth: Float, turns: Float, rotation: Float = 0f): Path {
    val path = Path()
    val steps = (turns * SPIRAL_STEPS_PER_TURN).toInt()
    for (i in 0..steps) {
        val t = i / SPIRAL_STEPS_PER_TURN.toFloat() * 2f * PI.toFloat()
        val r = r0 * exp(growth * t)
        val x = center.x + r * cos(t + rotation)
        val y = center.y + r * sin(t + rotation)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    return path
}

/** Polígono regular de [sides] lados inscrito en un círculo de radio [radius]. */
fun polygonPath(center: Offset, radius: Float, sides: Int, rotation: Float): Path {
    val path = Path()
    for (i in 0 until sides) {
        val a = rotation + i * 2f * PI.toFloat() / sides
        val x = center.x + radius * cos(a)
        val y = center.y + radius * sin(a)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/**
 * Fondo de la pantalla de inicio: rejilla de puntos, círculos, hexágono, estrella de dos
 * triángulos y una espiral blanca en el centro. Todo con trazos finos y casi invisibles,
 * salvo la espiral.
 */
@Composable
fun GeometryArt(modifier: Modifier = Modifier, scale: Float = 1f) {
    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val unit = size.minDimension / 2f * scale
        drawDotGrid()
        val line = Stroke(width = 1.dp.toPx())
        for (k in 1..4) drawCircle(SendoColors.GeometryLine, radius = unit * k / 4.6f, center = c, style = line)
        drawPath(polygonPath(c, unit * 0.82f, 6, PI.toFloat() / 6f), SendoColors.GeometryGreen, style = line)
        drawPath(polygonPath(c, unit * 0.82f, 3, -PI.toFloat() / 2f), SendoColors.GeometryGreen, style = line)
        drawPath(polygonPath(c, unit * 0.82f, 3, PI.toFloat() / 2f), SendoColors.GeometryGreen, style = line)
        drawLine(SendoColors.GeometryLine, Offset(c.x - unit, c.y), Offset(c.x + unit, c.y), line.width)
        drawLine(SendoColors.GeometryLine, Offset(c.x, c.y - unit), Offset(c.x, c.y + unit), line.width)
        val r0 = unit * 0.011f
        drawPath(
            spiralPath(c, r0, 0.17f, 4.2f, PI.toFloat()),
            SendoColors.White.copy(alpha = 0.28f),
            style = Stroke(width = 1.dp.toPx()),
        )
        drawPath(
            spiralPath(c, r0, 0.17f, 4.2f),
            SendoColors.White.copy(alpha = 0.85f),
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
        )
        drawCircle(SendoColors.Green, radius = 3.dp.toPx(), center = c)
    }
}

/** Espirales tenues en una esquina, para las pantallas con más contenido. */
@Composable
fun CornerSpiral(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val c = Offset(size.width, 0f)
        val line = Stroke(width = 1.dp.toPx())
        for (k in 1..5) {
            drawCircle(
                SendoColors.GeometryLine,
                radius = size.minDimension * k / 5f,
                center = c,
                style = line,
            )
        }
        drawPath(
            spiralPath(c, 2.dp.toPx(), 0.2f, 3.4f, 2.2f),
            SendoColors.White.copy(alpha = 0.16f),
            style = line,
        )
    }
}

private fun DrawScope.drawDotGrid() {
    val gap = 22.dp.toPx()
    val dot = 0.8.dp.toPx()
    var x = gap / 2
    while (x < size.width) {
        var y = gap / 2
        while (y < size.height) {
            drawCircle(SendoColors.GeometryLine, radius = dot, center = Offset(x, y))
            y += gap
        }
        x += gap
    }
}

/** Logo: hexágono verde con espiral blanca. */
@Composable
fun SendoLogo(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension / 2f - 1.dp.toPx()
        drawPath(polygonPath(c, r, 6, PI.toFloat() / 6f), SendoColors.Green, style = Stroke(width = 1.2.dp.toPx()))
        drawPath(
            spiralPath(c, r * 0.04f, 0.22f, 2.6f),
            SendoColors.White,
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

/** «sendo» en monoespaciada espaciada, con «do» en verde, junto al logo. */
@Composable
fun BrandHeader(modifier: Modifier = Modifier, fontSize: TextUnit = 22.sp, logo: Dp = 30.dp) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SendoLogo(logo)
        Text(
            buildAnnotatedString {
                append("sen")
                withStyle(SpanStyle(color = SendoColors.Green)) { append("do") }
            },
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = fontSize,
                letterSpacing = 4.sp,
                color = SendoColors.White,
            ),
        )
    }
}

/** Rombo verde que marca los títulos de sección. */
@Composable
fun SectionMark(modifier: Modifier = Modifier, color: Color = SendoColors.Green) {
    Canvas(modifier = modifier.size(8.dp)) {
        drawPath(polygonPath(Offset(size.width / 2, size.height / 2), size.minDimension / 2, 4, 0f), color)
    }
}

private const val SPIRAL_STEPS_PER_TURN = 90
