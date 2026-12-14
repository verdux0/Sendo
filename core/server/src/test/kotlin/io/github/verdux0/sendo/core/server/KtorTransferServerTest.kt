package io.github.verdux0.sendo.core.server

import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KtorTransferServerTest {
    private val loopback = InetAddress.getByName("127.0.0.1") as Inet4Address

    @Test
    fun startsServesAndStopsOnARealSocket() = runBlocking {
        val data = ByteArray(300_000) { (it % 7).toByte() }
        val library = SharedLibrary()
        val item = library.add(InMemoryFile("a.bin", data))
        val handle = withTimeout(10_000) {
            KtorTransferServer(ports = listOf(18080, 18081)).start(loopback, library, 60_000)
        }
        try {
            assertTrue(handle.linkUrl, handle.linkUrl.startsWith("http://127.0.0.1:"))
            val page = URI(handle.linkUrl).toURL().openConnection() as HttpURLConnection
            assertEquals(200, page.responseCode)
            val download = URI(
                handle.linkUrl.replace("/s/", "/d/") + "/" + item.id,
            ).toURL().openConnection() as HttpURLConnection
            assertArrayEquals(data, download.inputStream.use { it.readBytes() })
        } finally {
            withTimeout(10_000) { handle.stop() }
        }
    }
}
