package io.github.verdux0.sendo.core.server

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareRegistryTest {
    private var now = 1_000L
    private val registry = ShareRegistry(ttlMillis = 60_000L, clock = { now })

    @Test
    fun tokenHas128BitsInBase64Url() {
        val token = registry.create().token
        assertEquals(22, token.length)
        assertTrue(token.matches(Regex("[A-Za-z0-9_-]+")))
        assertEquals(16, Base64.getUrlDecoder().decode(token).size)
    }

    @Test
    fun tokensAreDifferent() {
        assertNotEquals(registry.create().token, registry.create().token)
    }

    @Test
    fun linkExpiresAfterTtl() {
        val share = registry.create()
        now += 59_999
        assertTrue(registry.lookup(share.token) is ShareRegistry.Lookup.Found)
        now += 1
        assertEquals(ShareRegistry.Lookup.Expired, registry.lookup(share.token))
    }

    @Test
    fun unknownAndNullTokens() {
        assertEquals(ShareRegistry.Lookup.Unknown, registry.lookup("nada"))
        assertEquals(ShareRegistry.Lookup.Unknown, registry.lookup(null))
    }

    @Test
    fun aRestartedServerKeepsItsToken() {
        val first = registry.create().token
        val again = ShareRegistry(60_000, { now }).create(first)
        assertEquals(first, again.token)
    }
}
