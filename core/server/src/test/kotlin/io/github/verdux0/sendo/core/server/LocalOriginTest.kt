package io.github.verdux0.sendo.core.server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalOriginTest {
    @Test
    fun localNetworkOriginsAreTrusted() {
        listOf(
            "http://192.168.43.1:8080",
            "http://10.0.0.5:8081",
            "http://172.20.1.1:8080",
            "http://169.254.3.4:8080",
            "http://[fe80::1]:8080",
            "http://[fd12:3456::1]:8080",
            "http://bar-de-ana.local:8080",
        ).forEach { assertTrue(it, LocalOrigin.isLocal(it)) }
    }

    @Test
    fun internetAndBrokenOriginsAreNot() {
        listOf(
            null, "", "null", "https://malo.example", "http://8.8.8.8", "http://172.32.0.1",
            "http://192.168.1.300", "http://[2001:db8::1]", "file:///sdcard/a.html", "http://local.example.com",
        ).forEach { assertFalse(it.toString(), LocalOrigin.isLocal(it)) }
    }

    @Test
    fun sameOriginComparesHostAndPort() {
        assertTrue(LocalOrigin.isSame("http://192.168.1.2:8080", "192.168.1.2:8080"))
        assertTrue(LocalOrigin.isSame("http://Bar.local:8080", "bar.local:8080"))
        assertTrue(LocalOrigin.isSame("http://localhost", "localhost:80"))
        assertFalse(LocalOrigin.isSame("http://192.168.1.2:8081", "192.168.1.2:8080"))
        assertFalse(LocalOrigin.isSame("https://malo.example", "192.168.1.2:8080"))
    }
}
