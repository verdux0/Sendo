package io.github.verdux0.sendo.core.server

import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** El enlace de una sesión: un token que caduca. */
data class Share(val token: String, val expiresAtMillis: Long)

/**
 * Enlaces de la sesión (tarea S3-01): token de 128 bits de [SecureRandom] en base64url,
 * válido hasta que caduca. Varios receptores pueden usarlo mientras tanto.
 */
class ShareRegistry(
    /** null: el enlace no caduca solo y vive hasta que se para el servidor. */
    private val ttlMillis: Long?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    private val shares = ConcurrentHashMap<String, Share>()

    sealed interface Lookup {
        data class Found(val share: Share) : Lookup

        data object Expired : Lookup

        data object Unknown : Lookup
    }

    /** Crea un enlace; con [token] reutiliza uno anterior (el servidor se reinicia en otra IP, R7-01). */
    fun create(token: String? = null): Share {
        val share = Share(token ?: newToken(), ttlMillis?.let { clock() + it } ?: Long.MAX_VALUE)
        shares[share.token] = share
        return share
    }

    fun lookup(token: String?): Lookup {
        val share = token?.let { shares[it] } ?: return Lookup.Unknown
        return if (clock() >= share.expiresAtMillis) Lookup.Expired else Lookup.Found(share)
    }

    fun clear() = shares.clear()

    private fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        /** 16 bytes = 128 bits. */
        const val TOKEN_BYTES = 16
    }
}
