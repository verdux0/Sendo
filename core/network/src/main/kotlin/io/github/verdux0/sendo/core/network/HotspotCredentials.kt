package io.github.verdux0.sendo.core.network

import java.security.SecureRandom

/** Nombre y contraseña que el dueño quiere para su red propia (modo A). */
data class HotspotCredentials(val ssid: String, val passphrase: String)

/** Problemas de lo escrito por el dueño, para explicarlos en la pantalla. */
enum class CredentialProblem {
    /** El nombre de una Wi-Fi admite como mucho 32 bytes (las tildes ocupan dos). */
    SSID_TOO_LONG,

    /** Sendo pide al menos [HotspotCredentialRules.MIN_PASS] caracteres (WPA2 admite 8, pero se rompen pronto). */
    PASS_TOO_SHORT,
    PASS_TOO_LONG,

    /** Solo letras, números y signos ASCII: otros caracteres fallan en muchos móviles. */
    PASS_NOT_ASCII,

    /** Largo, pero fácil de adivinar: palabras típicas, repeticiones o pocos símbolos distintos. */
    PASS_WEAK,
}

/**
 * Reglas puras del nombre y la contraseña (tarea N6-01). Android solo deja elegirlos a una app
 * desde Android 17 (API 37, `SoftApConfiguration.Builder.setWifiSsid` y `setPassphrase`); antes
 * los genera él al azar.
 */
object HotspotCredentialRules {
    const val MAX_SSID_BYTES = 32

    /**
     * Mínimo para una contraseña escrita por el dueño (C5-06). Con WPA2 quien capture la conexión
     * puede probar contraseñas sin estar conectado; una corta o escrita por una persona cae pronto.
     */
    const val MIN_PASS = 16
    const val MAX_PASS = 63
    const val DEFAULT_SSID = "Sendo"

    /** Primera versión de Android (API) que deja elegir nombre y contraseña. */
    const val MIN_API = 37

    /** 20 símbolos de 31: unos 99 bits de azar. Se muestran en grupos de 4 para leerlos. */
    const val RANDOM_PASS_SYMBOLS = 20
    private const val GROUP = 4
    private const val ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"

    /** Mínimo de caracteres distintos para no considerarla débil. */
    private const val MIN_DISTINCT = 8

    /** Trozos que no deben aparecer: palabras y secuencias típicas. */
    private val COMMON = listOf(
        "password", "contrasena", "contraseña", "qwerty", "asdf", "zxcv", "123456", "234567", "345678",
        "456789", "987654", "abcdef", "sendo", "fiesta", "admin", "iloveyou", "teamo", "111111", "000000",
    )

    fun problems(ssid: String, pass: String): List<CredentialProblem> = buildList {
        if (ssid.trim().toByteArray(Charsets.UTF_8).size > MAX_SSID_BYTES) add(CredentialProblem.SSID_TOO_LONG)
        if (pass.isNotEmpty()) {
            if (pass.length < MIN_PASS) add(CredentialProblem.PASS_TOO_SHORT)
            if (pass.length > MAX_PASS) add(CredentialProblem.PASS_TOO_LONG)
            if (pass.any { it.code !in PRINTABLE_ASCII }) add(CredentialProblem.PASS_NOT_ASCII)
            if (pass.length >= MIN_PASS && isWeak(pass)) add(CredentialProblem.PASS_WEAK)
        }
    }

    /** Contraseña fácil de adivinar aunque sea larga. */
    fun isWeak(pass: String): Boolean {
        val lower = pass.lowercase()
        if (lower.toSet().size < MIN_DISTINCT) return true
        return COMMON.any { it in lower }
    }

    /**
     * Lo que se pide a Android (desde Android 17). Sin nombre se usa «Sendo-» y 4 símbolos al azar,
     * para que dos redes Sendo cercanas no se llamen igual; sin contraseña se genera una aleatoria
     * nueva en cada sesión (C5-06). Si algo es inválido, null: Android elige al azar, mejor que
     * una red que no arranca.
     */
    fun resolve(
        ssid: String,
        pass: String,
        random: () -> String = ::randomPassphrase,
        suffix: () -> String = ::randomSuffix,
    ): HotspotCredentials? {
        val name = ssid.trim()
        if (problems(name, pass).isNotEmpty()) return null
        return HotspotCredentials(
            ssid = name.ifEmpty { "$DEFAULT_SSID-${suffix()}" },
            passphrase = pass.ifEmpty { random() },
        )
    }

    fun randomSuffix(rnd: SecureRandom = SecureRandom()): String =
        String(CharArray(GROUP) { ALPHABET[rnd.nextInt(ALPHABET.length)] }).uppercase()

    /** Ejemplo: `k7mq-2xpf-…` (20 símbolos al azar en 5 grupos). */
    fun randomPassphrase(rnd: SecureRandom = SecureRandom()): String {
        val symbols = CharArray(RANDOM_PASS_SYMBOLS) { ALPHABET[rnd.nextInt(ALPHABET.length)] }
        return String(symbols).chunked(GROUP).joinToString("-")
    }

    private val PRINTABLE_ASCII = 0x20..0x7E
}
