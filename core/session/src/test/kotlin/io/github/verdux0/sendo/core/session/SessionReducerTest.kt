package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.LocalNetwork
import io.github.verdux0.sendo.core.network.NetMode
import io.github.verdux0.sendo.core.server.ServerEvent
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionReducerTest {
    private val net = LocalNetwork(
        NetMode.HOTSPOT_LOCAL,
        "Red",
        "clave",
        InetAddress.getByName("10.0.0.1") as Inet4Address,
    ) {}
    private val sharing = SessionState.Sharing(net, "WIFI:;;", "http://10.0.0.1:8080/s/t")

    private fun reduce(state: SessionState, event: ServerEvent) = SessionReducer.reduce(state, event)

    @Test
    fun peerOpenedMarksSharing() {
        assertEquals(sharing.copy(peerOpened = true), reduce(sharing, ServerEvent.PeerOpened))
    }

    @Test
    fun progressTracksTheLastTransfer() {
        assertEquals(
            Transfer("a", 40, 100),
            (reduce(sharing, ServerEvent.Progress("a", 40, 100)) as SessionState.Sharing).transfer,
        )
    }

    @Test
    fun completedCountsAndClearsItsTransfer() {
        val busy = sharing.copy(transfer = Transfer("a", 90, 100))
        val done = reduce(busy, ServerEvent.Completed("a")) as SessionState.Sharing
        assertEquals(1, done.completedDownloads)
        assertNull(done.transfer)
        // Si termina otro archivo, la descarga en curso se mantiene.
        val other = reduce(busy, ServerEvent.Completed("b")) as SessionState.Sharing
        assertEquals(Transfer("a", 90, 100), other.transfer)
    }

    @Test
    fun zipAndUploadsAreCounted() {
        val afterZip = reduce(sharing, ServerEvent.ZipCompleted) as SessionState.Sharing
        assertEquals(1, afterZip.completedDownloads)
        val afterUpload = reduce(afterZip, ServerEvent.Uploaded("x")) as SessionState.Sharing
        assertEquals(1, afterUpload.uploadsReceived)
    }

    @Test
    fun expiredFinishesRememberingDownloads() {
        val busy = sharing.copy(completedDownloads = 3)
        assertEquals(SessionState.Finished(EndReason.EXPIRED, 3), reduce(busy, ServerEvent.Expired))
    }

    @Test
    fun lateEventsDoNotReopenEndedSessions() {
        val ended = listOf(
            SessionState.Idle,
            SessionState.StartingNetwork,
            SessionState.Finished(EndReason.IDLE, 0),
            SessionState.Failed(SessionError.NoNetwork(null)),
        )
        val events = listOf(ServerEvent.PeerOpened, ServerEvent.Progress("a", 1, 2), ServerEvent.Completed("a"))
        for (state in ended) {
            for (event in events) {
                assertSame(state, reduce(state, event))
            }
        }
    }

    @Test
    fun finishKeepsEndedStates() {
        val failed = SessionState.Failed(SessionError.NoNetwork(null))
        assertSame(failed, SessionReducer.finish(failed, EndReason.IDLE))
        assertSame(SessionState.Idle, SessionReducer.finish(SessionState.Idle, EndReason.IDLE))
        assertEquals(
            SessionState.Finished(EndReason.IDLE, 0),
            SessionReducer.finish(SessionState.StartingNetwork, EndReason.IDLE),
        )
    }

    @Test
    fun isActiveOnlyWhileServing() {
        assertTrue(sharing.isActive)
        assertTrue(SessionState.StartingNetwork.isActive)
        assertTrue(!SessionState.Idle.isActive)
        assertTrue(!SessionState.Finished(EndReason.EXPIRED, 1).isActive)
    }
}
