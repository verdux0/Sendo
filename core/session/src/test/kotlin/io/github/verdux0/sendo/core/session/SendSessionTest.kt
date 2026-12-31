package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.Announcement
import io.github.verdux0.sendo.core.network.DiscoveryRules
import io.github.verdux0.sendo.core.network.FoundServer
import io.github.verdux0.sendo.core.network.InterfaceAddress
import io.github.verdux0.sendo.core.network.LocalNetwork
import io.github.verdux0.sendo.core.network.NetError
import io.github.verdux0.sendo.core.network.NetMode
import io.github.verdux0.sendo.core.network.NetWatch
import io.github.verdux0.sendo.core.network.NetworkSource
import io.github.verdux0.sendo.core.network.SendoBeacon
import io.github.verdux0.sendo.core.network.ServerDiscovery
import io.github.verdux0.sendo.core.server.Beacon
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
            token: String?,
        ): ServerHandle {
            servedLibrary = library
            servedExtras = extras
            return ServerHandle("http://192.168.1.20:8080/s/tok", "tok", events, stop = { serverStopped = true })
        }
    }

    private val hotspotNet = object : NetworkSource {
        override val mode = NetMode.HOTSPOT_LOCAL

        override suspend fun acquire() =
            LocalNetwork(NetMode.HOTSPOT_LOCAL, "Sendo-1", "clave", ip, close = { netClosed = true })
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
        // El host entra con su pase, que va en el fragmento del enlace.
        val url = (session.state.value as SessionState.Sharing).hostChatUrl!!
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
        assertEquals(SessionState.Idle, session.state.value)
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
        // En un punto Wi-Fi propio no se cede el sitio: solo se pasa la #ayuda al más antiguo.
        val session =
            SendSession(
                backgroundScope,
                hotspotNet,
                server,
                uploadDir,
                discovery = discovery,
                finder = finderOf(discovery) { found.value },
                clock = { 500 },
            )
        session.start(emptyList(), chat = ChatOptions(hostNick = "verdu", serverName = "Fiesta"))
        runCurrent()
        assertEquals(Announcement("Fiesta", "192.168.1.20", 8080, "/s/tok", 500), announced.single())
        assertEquals(Beacon("Fiesta", "/s/tok", 500), servedExtras!!.beacon())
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
    fun restartingWaitsForTheOldSessionToCloseFirst() = runTest {
        val steps = mutableListOf<String>()
        val ordered = object : TransferServer {
            override suspend fun start(
                host: Inet4Address,
                library: SharedLibrary,
                ttlMillis: Long?,
                extras: ServerExtras,
                token: String?,
            ): ServerHandle {
                steps += "start"
                return ServerHandle("http://192.168.1.20:8080/s/tok", "tok", events, stop = { steps += "stop" })
            }
        }
        val session = SendSession(backgroundScope, network, ordered, uploadDir, ttlMillis = 60_000)
        session.start(chat = ChatOptions(hostNick = "verdu", serverName = "Fiesta"))
        runCurrent()
        session.start(chat = ChatOptions(hostNick = "verdu", serverName = "Fiesta"))
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(listOf("start", "stop", "start"), steps)
        assertTrue((session.state.value as SessionState.Sharing).hostChatUrl != null)
    }

    @Test
    fun stoppedServerCanBeResumedWithSameLinkChatAndHostFiles() = runTest {
        val tokens = mutableListOf<String?>()
        val remembering = object : TransferServer {
            override suspend fun start(
                host: Inet4Address,
                library: SharedLibrary,
                ttlMillis: Long?,
                extras: ServerExtras,
                token: String?,
            ): ServerHandle {
                tokens += token
                servedLibrary = library
                servedExtras = extras
                val t = token ?: "tok"
                return ServerHandle("http://192.168.1.20:8080/s/$t", t, events, stop = {})
            }
        }
        val session = SendSession(backgroundScope, network, remembering, uploadDir, ttlMillis = 60_000)
        session.start(listOf(foto), chat = ChatOptions(hostNick = "verdu", serverName = "Fiesta"))
        runCurrent()
        val hostUrl = (session.state.value as SessionState.Sharing).hostChatUrl!!
        val chat = servedExtras!!.chat!!
        val visitor = chat.open(send = { true }, close = {})
        visitor.receive("{\"t\":\"hello\",\"nick\":\"ana\"}")
        visitor.receive("{\"t\":\"say\",\"room\":\"ayuda\",\"text\":\"/crear fotos\"}")
        visitor.receive("{\"t\":\"say\",\"room\":\"fotos\",\"text\":\"hola a todos\"}")
        assertTrue(session.addFiles(listOf(file("sala.jpg")), room = "fotos"))
        // Una subida de un visitante no vuelve al reactivar.
        servedLibrary!!.add(UploadedFile(uploadDir.resolve("x"), "subida.jpg", "image/jpeg"), Owner.Visitor("ana"))
        assertNull(session.resumable.value)

        session.stop()
        val saved = session.resumable.value!!
        assertEquals("Fiesta", saved.name)
        assertEquals(NetMode.SAME_WIFI, saved.mode)
        assertEquals(2, saved.rooms)
        assertEquals(2, saved.files)

        session.start(
            chat = ChatOptions(hostNick = "verdu", serverName = "Fiesta"),
            resume = saved,
        )
        runCurrent()
        // Se usa una vez: ya no queda nada guardado.
        assertNull(session.resumable.value)
        assertEquals(listOf(null, "tok"), tokens)
        val sharing = session.state.value as SessionState.Sharing
        // Mismo enlace y mismo pase de host; sigue siendo el host, no un heredero.
        assertEquals(hostUrl, sharing.hostChatUrl)
        assertNull(sharing.inheritedFrom)
        assertEquals(listOf("foto.jpg"), session.items.value.map { it.file.name })
        val extras = servedExtras!!
        assertEquals(listOf("sala.jpg"), extras.roomLibrary("fotos")!!.items.value.map { it.file.name })
        val sent = mutableListOf<String>()
        val back = extras.chat!!.open(send = {
            sent += it
            true
        }, close = {})
        back.receive("{\"t\":\"hello\",\"nick\":\"luis\"}")
        back.receive("{\"t\":\"join\",\"room\":\"fotos\"}")
        assertTrue(sent.joinToString().contains("hola a todos"))
        session.stop()
    }

    @Test
    fun startingFromScratchForgetsTheStoppedServer() = runTest {
        val session = SendSession(backgroundScope, network, server, uploadDir, ttlMillis = 60_000)
        session.start(chat = ChatOptions(hostNick = "verdu"))
        runCurrent()
        session.stop()
        assertTrue(session.resumable.value != null)
        session.start(chat = ChatOptions(hostNick = "verdu"))
        runCurrent()
        session.stop()
        // Se guarda solo el último: el de cero ha sustituido al anterior.
        val saved = session.resumable.value!!
        session.forgetResumable()
        assertNull(session.resumable.value)
        assertTrue(saved.files == 0)
    }

    @Test
    fun failedResumeKeepsTheSavedServerToRetry() = runTest {
        val session = SendSession(backgroundScope, network, server, uploadDir, ttlMillis = 60_000)
        session.start(listOf(foto))
        runCurrent()
        session.stop()
        val saved = session.resumable.value!!
        session.start(sources = listOf(failing(NetMode.SAME_WIFI) { NetError.NoNetwork() }), resume = saved)
        runCurrent()
        val failed = session.state.value as SessionState.Failed
        assertTrue(failed.resuming)
        assertEquals(saved, session.resumable.value)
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
                token: String?,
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

    // ---------------------------------------------------------------- R7-01: vigilar la red

    private class MovingServer : TransferServer {
        val started = mutableListOf<Pair<String, String?>>()
        var stopped = 0

        override suspend fun start(
            host: Inet4Address,
            library: SharedLibrary,
            ttlMillis: Long?,
            extras: ServerExtras,
            token: String?,
        ): ServerHandle {
            started += host.hostAddress!! to token
            val t = token ?: "tok"
            return ServerHandle("http://${host.hostAddress}:8080/s/$t", t, MutableSharedFlow(), stop = { stopped++ })
        }
    }

    private fun wlan(address: String) = InterfaceAddress("wlan0", InetAddress.getByName(address) as Inet4Address)

    @Test
    fun newAddressRestartsTheServerWithTheSameToken() = runTest {
        var seen = listOf(wlan("192.168.1.20"))
        val moving = MovingServer()
        val session = SendSession(backgroundScope, network, moving, uploadDir, interfaces = { seen })
        session.start(chat = ChatOptions(hostNick = "ana", serverName = "Bar"))
        runCurrent()
        val pass = (session.state.value as SessionState.Sharing).hostChatUrl!!.substringAfter("#pase=")

        seen = listOf(wlan("192.168.1.57"))
        // Un solo vistazo raro no basta: hacen falta dos seguidos.
        advanceTimeBy(NetWatch.INTERVAL_MILLIS + 1)
        runCurrent()
        assertEquals(1, moving.started.size)
        advanceTimeBy(NetWatch.INTERVAL_MILLIS)
        runCurrent()

        assertEquals(listOf("192.168.1.20" to null, "192.168.1.57" to "tok"), moving.started)
        assertEquals(1, moving.stopped)
        val sharing = session.state.value as SessionState.Sharing
        assertEquals("http://192.168.1.57:8080/s/tok", sharing.linkQr)
        assertEquals("192.168.1.57", sharing.net.ipv4.hostAddress)
        // El host sigue con el mismo pase en la nueva dirección.
        assertEquals("http://192.168.1.57:8080/s/tok#pase=$pass", sharing.hostChatUrl)
        assertFalse(netClosed)
        session.stop()
    }

    @Test
    fun lostNetworkEndsTheSessionInsteadOfHanging() = runTest {
        var seen = listOf(wlan("192.168.1.20"))
        val session = SendSession(backgroundScope, network, server, uploadDir, interfaces = { seen })
        session.start(listOf(foto))
        runCurrent()
        seen = emptyList()
        advanceTimeBy(2 * NetWatch.INTERVAL_MILLIS + 1)
        runCurrent()
        assertEquals(SessionState.Finished(EndReason.NETWORK_LOST, 0), session.state.value)
        assertTrue(serverStopped)
        assertTrue(netClosed)
    }

    @Test
    fun hotspotStoppedBySystemEndsTheSession() = runTest {
        val stopped = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val hotspot = object : NetworkSource {
            override val mode = NetMode.HOTSPOT_LOCAL

            override suspend fun acquire() = LocalNetwork(NetMode.HOTSPOT_LOCAL, "Sendo-1", "clave", ip, close = {
                netClosed = true
            }, stopped = stopped)
        }
        val session = SendSession(backgroundScope, hotspot, server, uploadDir)
        session.start(listOf(foto))
        runCurrent()
        assertTrue(session.state.value is SessionState.Sharing)
        stopped.tryEmit(Unit)
        runCurrent()
        assertEquals(SessionState.Finished(EndReason.NETWORK_LOST, 0), session.state.value)
        assertTrue(netClosed)
    }

    // ---------------------------------------------------------------- R7-07: un servidor por red del local

    private fun discoveryOf(found: MutableStateFlow<List<FoundServer>>) = object : ServerDiscovery {
        override fun announce(announcement: Announcement) = AutoCloseable {}

        override fun browse() = found
    }

    /** Un buscador con [found] por mDNS, y cuyo `/sendo` de mentira contesta por cada uno de [answering]. */
    private fun finderOf(discovery: ServerDiscovery, answering: () -> List<FoundServer>) =
        ServerFinder(discovery) { url ->
            answering().firstOrNull {
                SendoBeacon.url(DiscoveryRules.serverLink(it.link)!!.host, DiscoveryRules.serverLink(it.link)!!.port) ==
                    url
            }
                ?.let {
                    "{\"n\":\"${it.name}\",\"p\":\"/s/${DiscoveryRules.serverLink(
                        it.link,
                    )!!.token}\",\"t\":${it.since}}"
                }
        }

    @Test
    fun aNewLocalServerYieldsEvenWhenTheRouterBlocksMdns() = runTest {
        // Nadie se anuncia por mDNS, pero el barrido de la subred encuentra al más antiguo.
        val older = FoundServer("Carlos", "http://192.168.1.30:8080/s/carlos", 900)
        var now = 1_000L
        val session = SendSession(
            backgroundScope,
            network,
            server,
            uploadDir,
            finder = finderOf(ServerDiscovery.None) { listOf(older) },
            clock = { now },
        )
        session.start(chat = ChatOptions(hostNick = "bruno", serverName = "Bruno"))
        now += 5_000
        runCurrent()
        assertEquals(SessionState.Finished(EndReason.YIELDED, 0, older.link), session.state.value)
    }

    @Test
    fun aNewLocalServerYieldsToAnOlderOne() = runTest {
        val found = MutableStateFlow<List<FoundServer>>(emptyList())
        var now = 1_000L
        val session =
            SendSession(
                backgroundScope,
                network,
                server,
                uploadDir,
                discovery = discoveryOf(found),
                finder = finderOf(discoveryOf(found)) { found.value },
                clock = { now },
            )
        session.start(chat = ChatOptions(hostNick = "bruno", serverName = "Bruno"))
        runCurrent()
        now += 5_000
        found.value = listOf(FoundServer("Carlos", "http://192.168.1.30:8080/s/carlos", 900))
        runCurrent()
        assertEquals(
            SessionState.Finished(EndReason.YIELDED, 0, "http://192.168.1.30:8080/s/carlos"),
            session.state.value,
        )
        // Antes de apagar, las páginas reciben el aviso de cierre (R7-12).
        advanceTimeBy(1_000)
        assertTrue(serverStopped)
    }

    @Test
    fun aLocalServerThatHasBeenRunningForAWhileDoesNotYield() = runTest {
        val found = MutableStateFlow<List<FoundServer>>(emptyList())
        var now = 1_000L
        val session =
            SendSession(
                backgroundScope,
                network,
                server,
                uploadDir,
                discovery = discoveryOf(found),
                finder = finderOf(discoveryOf(found)) { found.value },
                clock = { now },
            )
        session.start(chat = ChatOptions(hostNick = "bruno", serverName = "Bruno"))
        runCurrent()
        now += SendSession.YIELD_WINDOW_MILLIS
        found.value = listOf(FoundServer("Carlos", "http://192.168.1.30:8080/s/carlos", 900))
        runCurrent()
        assertTrue(session.state.value is SessionState.Sharing)
        session.stop()
    }

    @Test
    fun anHeirSeesWhoseServerItIsAndCannotChangeTheOwnersSettings() = runTest {
        val owner = io.github.verdux0.sendo.core.chat.ChatHub()
        owner.hostKey("ana")
        val session = SendSession(backgroundScope, network, server, uploadDir)
        session.start(
            chat = ChatOptions(hostNick = "leo", serverName = "Bar", restore = owner.snapshot()),
            takeover = Takeover("tok", null, "Bar", 100, emptyList()),
        )
        runCurrent()
        val sharing = session.state.value as SessionState.Sharing
        assertEquals("ana", sharing.inheritedFrom)
        assertTrue(sharing.hostChatUrl!!.startsWith("http://192.168.1.20:8080/s/tok#pase="))
        session.setUploadsAllowed(true)
        assertFalse(session.uploadsAllowed.value)
        session.stop()
    }
}
