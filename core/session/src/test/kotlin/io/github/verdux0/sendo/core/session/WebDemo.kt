package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.server.KtorTransferServer
import io.github.verdux0.sendo.core.server.Owner
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.server.ServerExtras
import io.github.verdux0.sendo.core.server.SharedLibrary
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Demostración manual (no corre en la CI): con SENDO_DEMO=1 arranca el servidor con chat en
 * 127.0.0.1:18100 durante [SENDO_DEMO_SECONDS] para probar la página en un navegador de verdad.
 */
class WebDemo {
    @Test
    fun serveForAWhile() = runBlocking {
        assumeTrue(System.getenv("SENDO_DEMO") == "1")
        val png = File(System.getenv("SENDO_DEMO_PNG") ?: "").takeIf { it.isFile }?.readBytes() ?: ByteArray(0)
        fun file(name: String, bytes: ByteArray, mime: String) = object : ServedFile {
            override val name = name
            override val size = bytes.size.toLong()
            override val mime = mime

            override fun openAt(offset: Long): InputStream =
                ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
        }
        val library = SharedLibrary()
        val rooms = ChatRooms(ChatOptions(hostNick = "verdu", serverName = "Demo"), library, null, onActivity = {})
        library.add(file("IMG_20240612_093512.png", png, "image/png"), Owner.Host)
        library.add(file("informe.pdf", "pdf".toByteArray(), "application/pdf"), Owner.Visitor("ana"))
        val ip = InetAddress.getByName("127.0.0.1") as Inet4Address
        val extras = ServerExtras(
            chat = rooms,
            roomLibrary = { rooms.library(it) },
            passOf = { k -> rooms.hub.passOf(k)?.let { io.github.verdux0.sendo.core.server.PassRef(it.id, it.nick) } },
            hostPass = {
                rooms.hub.passOf(rooms.hostKey)?.let { io.github.verdux0.sendo.core.server.PassRef(it.id, it.nick) }
            },
        )
        val handle = KtorTransferServer(ports = listOf(18_100)).start(ip, library, null, extras, "demo")
        File(System.getenv("SENDO_DEMO_OUT") ?: "demo-link.txt").writeText(handle.linkUrl + "\n" + rooms.hostKey)
        Thread.sleep((System.getenv("SENDO_DEMO_SECONDS") ?: "600").toLong() * 1000)
        handle.stop()
    }
}
