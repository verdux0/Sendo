package io.github.verdux0.sendo.core.session

import kotlin.coroutines.cancellation.CancellationException

/**
 * Como `runCatching`, pero deja pasar la cancelación: si no, un bucle cancelado se la traga y
 * sigue trabajando (registrando, anunciando) después de que su sesión haya terminado.
 */
internal inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
