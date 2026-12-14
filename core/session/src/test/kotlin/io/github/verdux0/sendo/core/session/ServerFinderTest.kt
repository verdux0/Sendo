package io.github.verdux0.sendo.core.session

import io.github.verdux0.sendo.core.network.Announcement
import io.github.verdux0.sendo.core.network.FoundServer
import io.github.verdux0.sendo.core.network.ServerDiscovery
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerFinderTest {
    private val self = InetAddress.getByName("192.168.1.20") as Inet4Address
    private val mdns = MutableStateFlow<List<FoundServer>>(emptyList())
    private val discovery = object : ServerDiscovery {
        override fun announce(announcement: Announcement) = AutoCloseable {}

        override fun browse() = mdns
    }

    /** Los `/sendo` que contestan: dirección → (nombre, token, desde). */
    private val beacons = mutableMapOf<String, Triple<String, String, Long>>()
    private val asked = mutableListOf<String>()
    private val finder = ServerFinder(discovery) { url ->
        asked += url
        beacons[url]?.let { (n, t, since) -> "{\"n\":\"$n\",\"p\":\"/s/$t\",\"t\":$since}" }
    }

    private fun server(name: String, ip: String, token: String, since: Long, port: Int = 8080): FoundServer {
        beacons["http://$ip:$port/sendo"] = Triple(name, token, since)
        return FoundServer(name, "http://$ip:$port/s/$token", since)
    }

    @Test
    fun watchKeepsOnlyAnnouncedServersThatAnswerOldestFirst() = runTest {
        val young = server("Joven", "192.168.1.31", "joven1", 500)
        val old = server("Viejo", "192.168.1.30", "viejo1", 100)
        val gone = FoundServer("Apagado", "http://192.168.1.32:8080/s/apagado", 50)
        mdns.value = listOf(young, gone, old)
        assertEquals(listOf(old, young), finder.watch().first())
    }

    @Test
    fun watchMergesMdnsAndSubnetWithoutRepeatingAServer() = runTest {
        val announced = server("Bar", "192.168.1.30", "barTok", 100)
        // El mismo servidor por la subred, y otro que solo se ve así (8083: el último puerto de la lista).
        val hidden = server("Casa", "192.168.1.40", "casaTok", 50, port = 8083)
        mdns.value = listOf(announced)
        val lists = finder.watch(self, sweepEveryMillis = 1_000, sweepForMillis = 0).take(3).toList()
        assertEquals(listOf(hidden, announced), lists.maxBy { it.size })
        // Al acabar los barridos, sigue solo con lo anunciado.
        assertEquals(listOf(announced), lists.last())
    }

    @Test
    fun firstFindsTheServerByAskingTheSubnetWhenMdnsIsSilent() = runTest {
        val bar = server("Bar", "192.168.1.1", "barTok", 100)
        assertEquals(bar, finder.first(self, hints = listOf("192.168.1.1")))
        // Empezó por la pista y no preguntó la página del servidor (no cuenta como visita).
        assertEquals("http://192.168.1.1:8080/sendo", asked.first())
        assertEquals(emptyList<String>(), asked.filter { "/s/" in it })
    }

    @Test
    fun firstIsNullWhenNobodyIsThere() = runTest {
        assertNull(finder.first(self))
        assertNull(finder.first(null))
    }

    @Test
    fun locateWaitsUntilTheNewServerAnswersWithThatToken() = runTest {
        var calls = 0
        val late = ServerFinder(discovery) { url ->
            calls++
            if (calls > 8 &&
                url == "http://192.168.1.30:8081/sendo"
            ) {
                "{\"n\":\"B\",\"p\":\"/s/nuevo1\",\"t\":1}"
            } else {
                null
            }
        }
        assertEquals("http://192.168.1.30:8081/s/nuevo1", late.locate("192.168.1.30", "nuevo1")?.link)
        assertNull(late.locate("192.168.1.30", "otroTok", tries = 2))
    }
}
