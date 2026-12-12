package io.github.verdux0.sendo.core.server

import java.io.InputStream
import java.io.OutputStream

/** Prueba de velocidad con el servidor (C5-17): bytes de relleno que van y vuelven, sin guardar nada. */
object SpeedTest {
    const val DEFAULT_MB = 8
    const val MAX_MB = 50
    private const val MIB = 1024L * 1024
    private val chunk = ByteArray(64 * 1024)

    fun bytes(mb: String?): Long = (mb?.toIntOrNull() ?: DEFAULT_MB).coerceIn(1, MAX_MB) * MIB

    fun write(out: OutputStream, bytes: Long) {
        var left = bytes
        while (left > 0) {
            val n = minOf(left, chunk.size.toLong()).toInt()
            out.write(chunk, 0, n)
            left -= n
        }
    }

    /** Lee y descarta como mucho [MAX_MB] MiB; devuelve cuántos bytes llegaron. */
    fun drain(input: InputStream): Long {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (total < MAX_MB * MIB) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
        }
        return total
    }
}
