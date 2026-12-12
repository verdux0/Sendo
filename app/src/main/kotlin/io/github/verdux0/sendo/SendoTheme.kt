package io.github.verdux0.sendo

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Paleta de la 1.0 (D6-01): negro, blanco, grises y verde. La misma que la galería web. */
object SendoColors {
    val Background = Color(0xFF070807)
    val Surface = Color(0xFF0F110F)
    val SurfaceHigh = Color(0xFF161A17)
    val Line = Color(0xFF262C27)
    val Grey = Color(0xFF8C958E)
    val GreyDim = Color(0xFF5B635D)
    val White = Color(0xFFEEF2EE)
    val Green = Color(0xFF4FE08A)
    val GreenDark = Color(0xFF1D3A28)
    val GreenLight = Color(0xFF9DF0BD)
    val OnGreen = Color(0xFF04130A)
    val Error = Color(0xFFFF7A70)

    /** Trazos de la geometría de fondo: apenas visibles sobre el negro. */
    val GeometryLine = Color(0xFF1B201C)
    val GeometryGreen = Color(0xFF1F3A2A)
}

private val scheme = darkColorScheme(
    primary = SendoColors.Green,
    onPrimary = SendoColors.OnGreen,
    primaryContainer = SendoColors.GreenDark,
    onPrimaryContainer = SendoColors.GreenLight,
    secondary = SendoColors.GreenLight,
    onSecondary = SendoColors.OnGreen,
    secondaryContainer = SendoColors.GreenDark,
    onSecondaryContainer = SendoColors.GreenLight,
    tertiary = SendoColors.White,
    background = SendoColors.Background,
    onBackground = SendoColors.White,
    surface = SendoColors.Background,
    onSurface = SendoColors.White,
    surfaceVariant = SendoColors.SurfaceHigh,
    onSurfaceVariant = SendoColors.Grey,
    surfaceContainerLowest = SendoColors.Background,
    surfaceContainerLow = SendoColors.Surface,
    surfaceContainer = SendoColors.Surface,
    surfaceContainerHigh = SendoColors.Surface,
    surfaceContainerHighest = SendoColors.Surface,
    outline = SendoColors.Line,
    outlineVariant = SendoColors.Line,
    error = SendoColors.Error,
    onError = SendoColors.OnGreen,
)

private val shapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
)

/** Alto mínimo de los botones principales: grandes y fáciles de pulsar. */
val BigButton = 56.dp

/** Siempre oscuro: es la identidad de la app, no depende del tema del sistema. */
@Composable
fun SendoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)
}
