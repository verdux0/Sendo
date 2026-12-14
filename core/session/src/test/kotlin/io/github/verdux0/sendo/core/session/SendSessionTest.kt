package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.Announcement
import io.github.verdux0.sendo.core.network.FoundServer
import io.github.verdux0.sendo.core.network.LocalNetwork
import io.github.verdux0.sendo.core.network.NetError
import io.github.verdux0.sendo.core.network.NetMode
import io.github.verdux0.sendo.core.network.NetworkSource
import io.github.verdux0.sendo.core.network.ServerDiscovery
import io.github.verdux0.sendo.core.server.Owner
import io.github.verdux0.sendo.core.server.ServedFile
import io.github.verdux0.sendo.core.server.ServerEvent
import io.github.verdux0.sendo.core.server.ServerExtras
import io.github.verdux0.sendo.core.server.ServerHandle
import io.github.verdux0.sendo.core.server.SharedLibrary
import io.github.verdux0.sendo.core.server.TransferServer
import io.github.verdux0.sendo.core.server.UploadedFile
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SendSessionTest {
    private val ip = InetAddress.getByName("192.168.1.20") as Inet4Address

    private fun file(name: String) = object : ServedFile {
        override val name = name
        override val size: Long = 10
        override val mime = "image/jpeg"

        override fun openAt(offset: Long): InputStream = ByteArrayInputStream(ByteArray(10))
    }

    private val foto = file("foto.jpg")
    private var netClosed = false
    private var serverStopped = false
    private var servedLibrary: SharedLibrary? = null
    private var servedExtras: ServerExtras? = null
    private val events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 16)
    private val uploadDir = Files.createTempDirectory("sendo-sesion").toFile()

    private val network = object : NetworkSource {
        override val mode = NetMode.SAME_WIFI

        override suspend fun acquire() = LocalNetwork(NetMode.SAME_WIFI, null, null, ip, close = { netClosed = true })
    }

    private val server = object : TransferServer {
        override suspend fun start(
            host: Inet4Address,
            library: SharedLibrary,
            ttlMillis: Long?,
            extras: ServerExtras,
        ): ServerHandle {
            servedLibrary = library
            servedExtras = extras
            return ServerHandle("http://192.168.1.20:8080/s/tok", "tok", events, stop = { serverStopped = true })
        }
    }

    private fun failing(mode: NetMode, error: () -> Throwable) = object : NetworkSource {
        override val mode = mode

        override suspend fun acquire(): LocalNetwork = throw error()
    }

    @Test
    fun serverStartsEmptyAndFilesAreAddedLater() = runTest {
        val session = SendSession(backgroundScope, network, server, uploadDir, ttlMillis = 60_000)
        session.start()
        runCurrent()
        val sharing = session.state.value as SessionState.Sharing
        assertEquals("http://192.168.1.20:8080/s/tok", sharing.linkQr)
        assertNull(sharing.wifiQr)
        assertTrue(session.items.value.isEmpty())

        assertTrue(session.addFiles(listOf(foto, file("b.jpg"))))
        runCurrent()
        assertEquals(listOf("foto.jpg", "b.jpg"), session.items.value.map { it.file.name })
        assertEquals(session.items.value, servedLibrary!!.items.value)

        session.remove(session.items.value.first().id)
        runCurrent()
        assertEquals(listOf("b.jpg"), session.items.value.map { it.file.name })
        session.stop()
    }

    @Test
    fun chatSessionGivesEachRoomItsLibraryAndForgetsAllOnStop() = runTest {
        val session = SendSession(backgroundScope, network, server, uploadDir, ttlMillis = 60_000)
        session.start(
            listOf(foto),
            chat = ChatOptions(hostNick = "verdu", serverName = "Fiesta"),
            knownWifi = KnownWifi("Router-casa", "clave-larga-del-router"),
        )
        runCurrent()
        val extras = servedExtras!!
        val chat = extras.chat!!
        // La sala principal usa la biblioteca de la sesión.
        assertEquals(servedLibrary, extras.roomLibrary("general"))
        assertNull(extras.roomLibrary("no-existe"))
        // El dueño entra con su pase, que va en el fragmento del enlace.
        val url = session.hostChatUrl.value!!
        assertTrue(url, url.startsWith("http://192.168.1.20:8080/s/tok#pase="))
        val sent = mutableListOf<String>()
        val visitor = chat.open(send = {
            sent += it
            true
        }, close = {})
        visitor.receive("{\"t\":\"hello\",\"nick\":\"ana\"}")
        visitor.receive("{\"t\":\"say\",\"room\":\"ayuda\",\"text\":\"/crear fotos\"}")
        val roomLibrary = extras.roomLibrary("fotos")!!
        assertTrue(roomLibrary !== servedLibrary)
        assertTrue(sent.any { it.contains("\"t\":\"joined\"") })
        // En modo router (C5-12) se enseña el QR de la red del router.
        val sharing = session.state.value as SessionState.Sharing
        assertEquals("WIFI:T:WPA;S:Router-casa;P:clave-larga-del-router;;", sharing.wifiQr)
        val join = extras.joinInfo()!!
        assertEquals("Router-casa", join.ssid)
        assertTrue(join.linkQrSvg.startsWith("<svg"))

        session.stop()
        assertNull(session.hostChatUrl.value)
        assertNull(extras.roomLibrary("fotos"))
    }

    @Test
    fun chatSessionAnnouncesItselfAndHandsHelpToAnOlderServer() = runTest {
        val announced = mutableListOf<Announcement>()
        var closedAnnouncements = 0
        val found = MutableStateFlow<List<FoundServer>>(emptyList())
        val discovery = object : ServerDiscovery {
            override fun announce(announcement: Announcement): AutoCloseable {
                announced += announcement
                return AutoCloseable { closedAnnouncements++ }
            }

            override fun browse() = found
        }
        val session = SendSession(backgroundScope, network, server, uploadDir, discovery = discovery, clock = { 500 })
        session.start(emptyList(), chat = ChatOptions(hostNick = "verdu", serverName = "Fiesta"))
        runCurrent()
        assertEquals(Announcement("Fiesta", "192.168.1.20", 8080, "/s/tok", 500), announced.single())
        val extras = servedExtras!!
        assertNull(extras.directory().helpAt)
        found.value = listOf(FoundServer("Casa", "http://192.168.1.30:8080/s/otro", 100))
        runCurrent()
        assertEquals("http://192.168.1.30:8080/s/otro", extras.directory().helpAt)
        assertEquals(listOf("Casa"), extras.directory().peers.map { it.name })
        session.setServerName("Fiesta 2")
        assertEquals("Fiesta 2", announced.last().name)
        session.stop()
        assertEquals(2, closedAnnouncements)
    }

    @Test
    fun startsWithChosenFilesAndCountsDownloads() = runTest {
        val session = SendSession(backgroundScope, network, server, ttlMillis = 60_000)
        session.start(listOf(foto))
        runCurrent()
        val id = session.items.value.single().id
        events.emit(ServerEvent.PeerOpened)
        events.emit(ServerEvent.Progress(id, 5, 10))
        runCurrent()
        assertEquals(Transfer(id, 5, 10), (session.state.value as SessionState.Sharing).transfer)
        events.emit(ServerEvent.Completed(id))
        runCurrent()
        val sharing = session.state.value as SessionState.Sharing
        assertTrue(sharing.peerOpened)
        assertNull(sharing.transfer)
        assertEquals(1, sharing.completedDownloads)
        session.stop()
    }

    @Test
    fun stopClosesEverythingAndDeletesUploads() = runTest {
        val session = SendSession(backgroundScope, network, server, uploadDir, ttlMillis = 60_000)
        session.start()
        runCurrent()
        session.setUploadsAllowed(true)
        runCurrent()
        assertTrue(session.uploadsAllowed.value)
        val stored = java.io.File(uploadDir, "subida.txt").apply { writeText("hola") }
        servedLibrary!!.add(UploadedFile(stored, stored.name, "text/plain"), Owner.Visitor("neo"))
        session.stop()
        runCurrent()
        assertTrue(serverStopped)
        assertTrue(netClosed)
        assertFalse(stored.exists())
        assertTrue(session.items.value.isEmpty())
        assertFalse(session.uploadsAllowed.value)
        assertEquals(SessionState.Idle, session.state.value)
        assertFalse(session.addFiles(listOf(foto)))
    }

    @Test
    fun uploadsCannotBeAllowedWithoutFolder() = runTest {
        val session = SendSession(backgroundScope, network, server, uploadDir = null)
        session.start()
        runCurrent()
        session.setUploadsAllowed(true)
        runCurrent()
        assertFalse(session.uploadsAllowed.value)
        session.stop()
    }

    @Test
    fun expiresAfterTtlAndCloses() = runTest {
        val session = SendSession(backgroundScope, network, server, ttlMillis = 60_000, idleMillis = 120_000)
        session.start(listOf(foto))
        runCurrent()
        advanceTimeBy(60_001)
        runCurrent()
        assertEquals(SessionState.Finished(EndReason.EXPIRED, 0), session.state.value)
        assertTrue(serverStopped)
        assertTrue(netClosed)
    }

    @Test
    fun serverThatNeverStartsFailsInsteadOfHanging() = runTest {
        val stuck = object : TransferServer {
            override suspend fun start(
                host: Inet4Address,
                library: SharedLibrary,
                ttlMillis: Long?,
                extras: ServerExtras,
            ): ServerHandle = kotlinx.coroutines.awaitCancellation()
        }
        val session = SendSession(backgroundScope, network, stuck)
        session.start(listOf(foto))
        runCurrent()
        assertEquals(SessionState.StartingNetwork, session.state.value)
        advanceTimeBy(SendSession.START_TIMEOUT_MILLIS + 1)
        runCurrent()
        val state = session.state.value as SessionState.Failed
        assertTrue(state.reason is SessionError.ServerFailed)
        assertEquals(listOf(foto), state.files)
        assertTrue(netClosed)
    }

    @Test
    fun startIsVisibleSynchronously() = runTest {
        val session = SendSession(backgroundScope, network, server)
        session.start()
        assertEquals(SessionState.StartingNetwork, session.state.value)
        session.stop()
    }

    @Test
    fun usesHotspotSourceWithWifiQr() = runTest {
        val hotspot = object : NetworkSource {
            override val mode = NetMode.HOTSPOT_LOCAL

            override suspend fun acquire() = LocalNetwork(mode, "AndroidShare_1", "clave123", ip) { netClosed = true }
        }
        val session = SendSession(backgroundScope, network, server)
        session.start(sources = listOf(hotspot))
        runCurrent()
        val sharing = session.state.value as SessionState.Sharing
        assertEquals("WIFI:T:WPA;S:AndroidShare_1;P:clave123;;", sharing.wifiQr)
        session.stop()
        assertTrue(netClosed)
    }

    @Test
    fun fallsBackToNextSourceAndRemembersWhy() = runTest {
        val session = SendSession(backgroundScope, network, server)
        session.start(sources = listOf(failing(NetMode.HOTSPOT_LOCAL) { NetError.NoChannel() }, network))
        runCurrent()
        val sharing = session.state.value as SessionState.Sharing
        assertEquals(NetMode.SAME_WIFI, sharing.net.mode)
        assertTrue(sharing.fallbackFrom is NetError.NoChannel)
        session.stop()
    }

    @Test
    fun allSourcesFailingReportsFirstError() = runTest {
        val session = SendSession(backgroundScope, network, server)
        session.start(
            listOf(foto),
            listOf(
                failing(NetMode.HOTSPOT_LOCAL) { NetError.NoChannel() },
                failing(NetMode.SAME_WIFI) { NetError.NoNetwork() },
            ),
        )
        runCurrent()
        val failed = session.state.value as SessionState.Failed
        assertTrue((failed.reason as SessionError.NoNetwork).cause is NetError.NoChannel)
        assertEquals(listOf(foto), failed.files)
    }

    @Test
    fun shutsDownAfterIdleTimeRememberingDownloads() = runTest {
        val session = SendSession(backgroundScope, network, server, ttlMillis = 60_000, idleMillis = 10_000)
        session.start(listOf(foto))
        runCurrent()
        events.emit(ServerEvent.Completed(session.items.value.single().id))
        runCurrent()
        advanceTimeBy(9_000)
        runCurrent()
        assertTrue(session.state.value is SessionState.Sharing)
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(SessionState.Finished(EndReason.IDLE, 1), session.state.value)
        assertTrue(serverStopped)
        assertTrue(netClosed)
    }

    @Test
    fun ownerActivityResetsIdleTimer() = runTest {
        val session = SendSession(backgroundScope, network, server, ttlMillis = 60_000, idleMillis = 10_000)
        session.start()
        runCurrent()
        advanceTimeBy(8_000)
        session.addFiles(listOf(foto))
        runCurrent()
        advanceTimeBy(8_000)
        events.emit(ServerEvent.PeerOpened)
        runCurrent()
        advanceTimeBy(8_000)
        runCurrent()
        assertTrue(session.state.value is SessionState.Sharing)
        session.stop()
    }

    @Test
    fun withoutTtlOnlyIdlenessCloses() = runTest {
        val session = SendSession(backgroundScope, network, server, idleMillis = 10 * 60_000L)
        session.start(listOf(foto))
        runCurrent()
        repeat(6) {
            advanceTimeBy(9 * 60_000L)
            events.emit(ServerEvent.PeerOpened)
            runCurrent()
        }
        // 54 minutos con actividad: sigue abierta.
        assertTrue(session.state.value is SessionState.Sharing)
        advanceTimeBy(10 * 60_000L + 1)
        runCurrent()
        assertEquals(SessionState.Finished(EndReason.IDLE, 0), session.state.value)
    }

    @Test
    fun closesWhenTheSystemTakesTheNetworkAway() = runTest {
        val lost = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val hotspot = object : NetworkSource {
            override val mode = NetMode.HOTSPOT_LOCAL

            override suspend fun acquire() =
                LocalNetwork(mode, "AndroidShare_1", "clave123", ip, lost = lost) { netClosed = true }
        }
        val session = SendSession(backgroundScope, hotspot, server)
        session.start(listOf(foto), chat = ChatOptions(hostNick = "verdu", serverName = "Fiesta"))
        runCurrent()
        assertTrue(session.state.value is SessionState.Sharing)
        lost.emit(Unit)
        runCurrent()
        assertEquals(SessionState.Finished(EndReason.NETWORK_LOST, 0), session.state.value)
        assertTrue(serverStopped)
        assertTrue(netClosed)
    }

    @Test
    fun chatServerDoesNotCloseForIdleness() = runTest {
        val session = SendSession(backgroundScope, network, server, idleMillis = 10_000)
        session.start(emptyList(), chat = ChatOptions(hostNick = "verdu", serverName = "Fiesta"))
        runCurrent()
        // Una hora sin nadie conectado: un servidor con chat sigue abierto hasta «Detener».
        advanceTimeBy(60 * 60_000L)
        runCurrent()
        assertTrue(session.state.value is SessionState.Sharing)
        session.stop()
        assertTrue(serverStopped)
    }
}
