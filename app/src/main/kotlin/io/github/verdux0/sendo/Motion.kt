package io.github.verdux0.sendo

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle

/*
 * Movimiento de la app: cambios cortos (180–260 ms) con las curvas de Material 3. Si en Android se
 * quitan las animaciones (accesibilidad), Compose las salta solo: aquí no se fuerza ninguna.
 */

/** «Emphasized decelerate» de Material 3: lo que entra llega rápido y frena suave. */
private val Decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

private const val ENTER_MS = 240
private const val FADE_IN_MS = 200
private const val FADE_IN_DELAY_MS = 40
private const val EXIT_MS = 180

/** Cuánto se desliza una pantalla al cambiar: una octava parte del ancho, solo un gesto. */
private const val SLIDE_FRACTION = 8

/**
 * Cambio de pantalla: fundido y un desplazamiento leve. [forward] (ir hacia dentro) entra por la
 * derecha; al volver, por la izquierda.
 */
internal fun screenChange(forward: Boolean): ContentTransform {
    val sign = if (forward) 1 else -1
    val enter = fadeIn(tween(FADE_IN_MS, FADE_IN_DELAY_MS, Decelerate)) +
        slideInHorizontally(tween(ENTER_MS, easing = Decelerate)) { sign * it / SLIDE_FRACTION }
    val exit = fadeOut(tween(EXIT_MS, easing = FastOutLinearInEasing)) +
        slideOutHorizontally(tween(EXIT_MS, easing = FastOutLinearInEasing)) { -sign * it / SLIDE_FRACTION }
    return enter togetherWith exit
}

/** Avisos y tarjetas que aparecen dentro de una pantalla: se abren hacia abajo y se funden. */
internal val Appear: EnterTransition =
    fadeIn(tween(FADE_IN_MS, FADE_IN_DELAY_MS, Decelerate)) + expandVertically(tween(ENTER_MS, easing = Decelerate))

internal val Disappear: ExitTransition =
    fadeOut(tween(EXIT_MS, easing = FastOutLinearInEasing)) +
        shrinkVertically(tween(EXIT_MS, easing = FastOutLinearInEasing))

/**
 * Solo un fundido de entrada (sin salida): para lo que no puede quedarse en pantalla al irse, como
 * las salas del anfitrión con su WebView.
 */
@Composable
internal fun FadeInOnce(content: @Composable () -> Unit) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(visibleState = shown, enter = fadeIn(tween(FADE_IN_MS, easing = Decelerate))) {
        content()
    }
}

/**
 * Mientras una pantalla se va (unos 180 ms convive con la que entra), su botón atrás no cuenta:
 * se le da un despachador propio que nadie usa, así el gesto solo llega a la pantalla nueva.
 */
@Composable
internal fun AnimatedVisibilityScope.BackOnlyWhileShown(host: Lifecycle, content: @Composable () -> Unit) {
    val leaving = transition.targetState != EnterExitState.Visible
    val real = LocalOnBackPressedDispatcherOwner.current
    val muted = remember(host) {
        object : OnBackPressedDispatcherOwner {
            override val lifecycle: Lifecycle = host
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
    }
    val owner = if (leaving || real == null) muted else real
    CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) { content() }
}
