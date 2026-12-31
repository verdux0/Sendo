package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.FoundServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkDirectoryTest {
    private val me = "http://10.0.0.2:8080/s/yo0000"

    @Test
    fun aloneKeepsTheHelpRoom() {
        val dir = NetworkDirectory.of(me, 100, listOf(FoundServer("Yo", me, 100)))
        assertEquals(emptyList<Any>(), dir.peers)
        assertNull(dir.helpAt)
    }

    @Test
    fun theOldestServerHoldsHelpAndPeersAreSortedWithoutDuplicates() {
        val leo = FoundServer("leo", "http://10.0.0.3:8080/s/leo000", 50)
        val ana = FoundServer("Ana", "http://10.0.0.4:8080/s/ana000", 200)
        val dir = NetworkDirectory.of(me, 100, listOf(leo, ana, leo))
        assertEquals(listOf("Ana", "leo"), dir.peers.map { it.name })
        assertEquals(leo.link, dir.helpAt)
        // Si yo soy el más antiguo, la #ayuda es mía.
        assertNull(NetworkDirectory.of(me, 10, listOf(leo, ana)).helpAt)
    }

    @Test
    fun aTieIsBrokenByTheLinkSoEveryServerAgrees() {
        val other = FoundServer("x", "http://10.0.0.1:8080/s/aaa000", 100)
        assertEquals(other.link, NetworkDirectory.of(me, 100, listOf(other)).helpAt)
        assertNull(NetworkDirectory.of(other.link, 100, listOf(FoundServer("y", me, 100))).helpAt)
    }

    @Test
    fun itsOwnAnnouncementIsDroppedByTokenEvenWithAnotherAddress() {
        // El propio anuncio con la IP vieja (tras un cambio de red) o antes de saber el enlace.
        val stale = FoundServer("server 1", "http://10.0.0.9:8081/s/yo0000", 100)
        val twin = FoundServer("server 1", "http://10.0.0.7:8080/s/otro00", 300)
        val dir = NetworkDirectory.of("", 100, listOf(stale, twin), selfToken = "yo0000")
        assertEquals(listOf(twin.link), dir.peers.map { it.link })
        assertNull("la #ayuda sigue siendo propia", dir.helpAt)
        assertEquals(dir.peers, NetworkDirectory.of(me, 100, listOf(stale, twin)).peers)
    }
}
