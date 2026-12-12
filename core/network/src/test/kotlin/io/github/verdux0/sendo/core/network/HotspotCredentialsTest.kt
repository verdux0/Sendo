package io.github.verdux0.sendo.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HotspotCredentialsTest {
    private val fixed = { "k7mq-2xpf-9tbn-4hwr-cze8" }
    private val tag = { "Q7KX" }

    @Test
    fun bothEmptyGetsSendoNameAndRandomPassword() {
        val expected = HotspotCredentials("Sendo-Q7KX", "k7mq-2xpf-9tbn-4hwr-cze8")
        assertEquals(expected, HotspotCredentialRules.resolve("", "", fixed, tag))
        assertEquals(expected, HotspotCredentialRules.resolve("   ", "", fixed, tag))
    }

    @Test
    fun nameAndPasswordAreUsed() {
        assertEquals(
            HotspotCredentials("Sendo-Casa", "cometa-verde-42-luna-rio"),
            HotspotCredentialRules.resolve(" Sendo-Casa ", "cometa-verde-42-luna-rio", fixed, tag),
        )
    }

    @Test
    fun missingFieldsGetDefaults() {
        assertEquals(
            HotspotCredentials("Mi red", "k7mq-2xpf-9tbn-4hwr-cze8"),
            HotspotCredentialRules.resolve("Mi red", "", fixed, tag),
        )
        assertEquals(
            HotspotCredentials("Sendo-Q7KX", "cometa-verde-42-luna-rio"),
            HotspotCredentialRules.resolve("", "cometa-verde-42-luna-rio", fixed, tag),
        )
    }

    @Test
    fun ssidLimitCountsBytes() {
        assertTrue(HotspotCredentialRules.problems("a".repeat(32), "").isEmpty())
        assertEquals(listOf(CredentialProblem.SSID_TOO_LONG), HotspotCredentialRules.problems("a".repeat(33), ""))
        // 17 «ñ» son 34 bytes en UTF-8.
        assertEquals(listOf(CredentialProblem.SSID_TOO_LONG), HotspotCredentialRules.problems("ñ".repeat(17), ""))
    }

    @Test
    fun passwordRules() {
        assertEquals(listOf(CredentialProblem.PASS_TOO_SHORT), HotspotCredentialRules.problems("", "k7mq2xpf9tbn4hw"))
        assertTrue(HotspotCredentialRules.problems("", "k7mq2xpf9tbn4hwr").isEmpty())
        val tooLong = "k7mq2xpf9tbn4hwr".repeat(4)
        assertEquals(listOf(CredentialProblem.PASS_TOO_LONG), HotspotCredentialRules.problems("", tooLong))
        assertEquals(
            listOf(CredentialProblem.PASS_NOT_ASCII, CredentialProblem.PASS_WEAK),
            HotspotCredentialRules.problems("", "micontraseñadecasa"),
        )
    }

    @Test
    fun weakPasswordsAreRejected() {
        assertEquals(listOf(CredentialProblem.PASS_WEAK), HotspotCredentialRules.problems("", "a".repeat(20)))
        assertEquals(listOf(CredentialProblem.PASS_WEAK), HotspotCredentialRules.problems("", "1234567890123456"))
        assertEquals(listOf(CredentialProblem.PASS_WEAK), HotspotCredentialRules.problems("", "MiPasswordSegura2026"))
        assertEquals(listOf(CredentialProblem.PASS_WEAK), HotspotCredentialRules.problems("", "fiestadeverano!!"))
    }

    @Test
    fun invalidInputFallsBackToRandomNetwork() {
        assertNull(HotspotCredentialRules.resolve("Red", "corta", fixed, tag))
        assertNull(HotspotCredentialRules.resolve("Red", "qwertyuiopasdfgh", fixed, tag))
    }

    @Test
    fun randomPassphraseIsValid() {
        repeat(50) {
            val pass = HotspotCredentialRules.randomPassphrase()
            assertEquals(24, pass.length)
            assertEquals(20, pass.count { c -> c != '-' })
            assertEquals(listOf(4, 4, 4, 4, 4), pass.split('-').map { p -> p.length })
            assertTrue(HotspotCredentialRules.problems("", pass).isEmpty())
        }
    }
}
