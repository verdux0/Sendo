package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.server.DirectFileServer
import io.github.verdux0.sendo.core.server.KtorTransferServer
import io.github.verdux0.sendo.core.server.RemoteFile
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.server.SharedLibrary
import io.github.verdux0.sendo.core.server.UploadPolicy
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** De punta a punta con servidores de verdad en 127.0.0.1: compartir, descargar e irse. */
class ReferenceClientTest {
    private val data = ByteArray(2_000_000) { (it % 239).toByte() }
    private val file = object : ServedFile {
        override val name = "vídeo.mp4"
        override val size = data.size.toLong()
        override val mime = "video/mp4"

        override fun openAt(offset: Long): InputStream =
            ByteArrayInputStream(data, offset.toInt(), data.size - offset.toInt())
    }
    private val loopback = InetAddress.getByName("127.0.0.1") as Inet4Address

    private fun get(url: String): Pair<Int, ByteArray> {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        return try {
            val code = conn.responseCode
            code to (if (code < 400) conn.inputStream else conn.errorStream).use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun scenario(direct: Boolean) = runBlocking {
        val library = SharedLibrary(UploadPolicy(Files.createTempDirectory("sendo-ref").toFile()))
        library.setUploadsAllowed(true)
        val handle = KtorTransferServer(ports = listOf(18_080, 18_081)).start(loopback, library)
        val base = handle.linkUrl.substringBefore("/s/")
        val client = ReferenceClient(
            base = base,
            token = handle.token,
            ownerId = "movil-de-ana-123",
            nick = { "Ana" },
            thumbnail = { null },
            direct = if (direct) DirectFileServer(firstPort = 18_090) else null,
            localIp = { loopback },
        )
        val running = launch(Dispatchers.IO) { client.run() }
        try {
            client.share(listOf(SharedRef("archivo-0001", "", file)))
            withTimeout(10_000) {
                while (!client.state.value.connected ||
                    client.state.value.direct != direct
                ) {
                    kotlinx.coroutines.delay(20)
                }
            }
            assertEquals(direct, client.state.value.direct)
            val item = library.items.value.single()
            assertTrue(item.file is RemoteFile)
            val (code, bytes) = withContext(Dispatchers.IO) { get("$base/d/${handle.token}/${item.id}") }
            assertEquals(200, code)
            assertArrayEquals(data, bytes)
            // También forzando el camino del servidor.
            val (code2, bytes2) = withContext(Dispatchers.IO) { get("$base/d/${handle.token}/${item.id}?via=servidor") }
            assertEquals(200, code2)
            assertArrayEquals(data, bytes2)
        } finally {
            running.cancelAndJoin()
        }
        // Se ha despedido: en gris para los demás.
        val (code, _) = withContext(Dispatchers.IO) {
            get("$base/d/${handle.token}/${library.items.value.single().id}")
        }
        assertEquals(409, code)
        handle.stop()
    }

    @Test
    fun throughTheServer() = scenario(direct = false)

    @Test
    fun directToTheSharer() = scenario(direct = true)
}
