package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.chat.ChatHub
import io.github.verdux0.sendo.core.network.BridgeQr
import io.github.verdux0.sendo.core.network.BridgeSocket
import io.github.verdux0.sendo.core.network.BridgeTransport
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Puente entre dos sesiones (C5-09) sobre sockets locales en lugar de Bluetooth. */
class BridgeLinksTest {
    /** Transporte de prueba: el anfitrión abre un puerto local y lo apunta con su id. */
    private class LoopbackTransport : BridgeTransport {
        val ports = java.util.concurrent.ConcurrentHashMap<String, Int>()
        override val supported = true

        override fun host(id: String) = channelFlow {
            val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
            ports[id] = server.localPort
            try {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    while (true) {
                        val s = server.accept()
                        send(BridgeSocket(s.getInputStream(), s.getOutputStream()) { s.close() })
                    }
                }
            } finally {
                server.close()
            }
        }

        override suspend fun connect(id: String): BridgeSocket {
            val port = ports[id] ?: throw IOException("No se encontró el puente")
            val s = Socket(InetAddress.getLoopbackAddress(), port)
            return BridgeSocket(s.getInputStream(), s.getOutputStream()) { s.close() }
        }
    }

    private fun hub(name: String) = ChatHub(serverName = name).also {
        it.hostKey("dueño")
        it.createHostRoom("general")
    }

    private fun user(hub: ChatHub, nick: String): MutableList<String> {
        val inbox = Collections.synchronizedList(mutableListOf<String>())
        val link = hub.open(send = {
            inbox += it
            true
        }, close = {})
        link.receive("{\"t\":\"hello\",\"nick\":\"$nick\"}")
        link.receive("{\"t\":\"join\",\"room\":\"general\"}")
        users[nick] = link
        return inbox
    }

    private val users = mutableMapOf<String, io.github.verdux0.sendo.core.chat.ChatLink>()

    @Test
    fun twoSessionsShareTheirRoomsThroughTheQr() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = LoopbackTransport()
        val fiesta = hub("Fiesta")
        val casa = hub("Casa")
        val hostState = MutableStateFlow<BridgeState>(BridgeState.Off)
        val joinState = MutableStateFlow<BridgeState>(BridgeState.Off)
        val host = BridgeLinks(scope, transport, fiesta, hostState)
        val guest = BridgeLinks(scope, transport, casa, joinState)
        try {
            val qr = host.host()!!
            withTimeout(5_000) { while (transport.ports.isEmpty()) delay(10) }
            assertFalse(guest.join("no es un qr"))
            assertTrue(guest.join(qr))
            withTimeout(5_000) { joinState.first { it == BridgeState.Linked(1) } }
            withTimeout(5_000) { hostState.first { it is BridgeState.Hosting && it.links == 1 } }
            withTimeout(5_000) { while (fiesta.bridgeCount() < 1 || casa.bridgeCount() < 1) delay(10) }
            user(fiesta, "ana")
            val leo = user(casa, "leo")
            users["ana"]!!.receive("{\"t\":\"say\",\"room\":\"general\",\"text\":\"hola\"}")
            withTimeout(5_000) { while (leo.none { "ana@Fiesta" in it && "hola" in it }) delay(10) }
            // Detener el anfitrión corta el puente en los dos lados.
            host.stop()
            withTimeout(5_000) { joinState.first { it is BridgeState.Failed } }
            assertEquals(BridgeState.Off, hostState.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aWrongKeyNeverLinks() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = LoopbackTransport()
        val fiesta = hub("Fiesta")
        val casa = hub("Casa")
        val hostState = MutableStateFlow<BridgeState>(BridgeState.Off)
        val joinState = MutableStateFlow<BridgeState>(BridgeState.Off)
        val host = BridgeLinks(scope, transport, fiesta, hostState)
        val guest = BridgeLinks(scope, transport, casa, joinState)
        try {
            val qr = BridgeQr.parse(host.host()!!)!!
            withTimeout(5_000) { while (transport.ports.isEmpty()) delay(10) }
            // Mismo id, otra clave: el apretón de manos falla y nadie queda enlazado.
            val forged = BridgeQr(qr.id, ByteArray(32) { 7 }).encode()
            assertTrue(guest.join(forged))
            withTimeout(5_000) { joinState.first { it is BridgeState.Failed } }
            assertEquals(0, fiesta.bridgeCount())
            assertEquals(0, casa.bridgeCount())
        } finally {
            scope.cancel()
        }
    }
}
