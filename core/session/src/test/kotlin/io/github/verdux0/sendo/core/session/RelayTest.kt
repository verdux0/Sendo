package io.github.verdux0.sendo.core.session

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RelayTest {
    private var now = 0L

    @Test
    fun followersKeepTheirOrderOfArrivalAndExpire() {
        val desk = RelayDesk { now }
        assertEquals(1, desk.register("aaaaaaaa1", "10.0.0.2"))
        now = 1_000
        assertEquals(2, desk.register("bbbbbbbb2", "10.0.0.3"))
        assertEquals(1, desk.register("aaaaaaaa1", "10.0.0.2"))
        assertEquals(listOf("10.0.0.2", "10.0.0.3"), desk.hosts())
        // El primero deja de apuntarse: el segundo pasa a ser el primero.
        now = 1_000 + RelayDesk.FRESH_MILLIS + 1
        assertEquals(1, desk.register("bbbbbbbb2", "10.0.0.3"))
        assertEquals(listOf("10.0.0.3"), desk.hosts())
    }

    @Test
    fun aSeededFollowerKeepsItsPlaceAfterARelay() {
        val desk = RelayDesk { now }
        desk.seed(listOf("10.0.0.5"))
        desk.register("cccccccc3", "10.0.0.9")
        // Llega después, pero ya iba en la lista del servidor anterior.
        assertEquals(1, desk.register("dddddddd4", "10.0.0.5"))
    }

    @Test
    fun handoffIsKnownOnlyAfterTheFirstFollowerAsksAgain() {
        val desk = RelayDesk { now }
        desk.register("aaaaaaaa1", "10.0.0.2")
        desk.startHandoff()
        assertFalse(desk.firstKnows())
        desk.register("aaaaaaaa1", "10.0.0.2")
        assertTrue(desk.firstKnows())
    }

    @Test
    fun wireRoundTrip() {
        val req = RelayWire.parseRequest(RelayWire.request("aaaaaaaa1", "leo", "h1"))!!
        assertEquals("leo", req.nick)
        assertEquals("h1", req.hash)
        assertNull(RelayWire.parseRequest("{\"id\":\"x\",\"nick\":\"leo\"}"))
        val a = RelayWire.parseAnswer(
            RelayWire.answer(RelayWire.Answer(1, true, listOf("10.0.0.2", "mal"), 5, "Fiesta", "h", "{}")),
        )!!
        assertEquals(listOf("10.0.0.2"), a.hosts)
        assertTrue(a.handoff)
        assertEquals("{}", a.snapshot)
    }

    /** Un anfitrión de mentira: contesta mientras [up], y [beacons] dice qué servidores responden. */
    private class FakeHttp : RelayHttp {
        var up = true
        var handoff = false
        var rank = 1
        var hosts = listOf("10.0.0.2")
        val beacons = mutableMapOf<String, String>()
        var posts = 0

        override fun post(url: String, body: String): RelayHttp.Reply {
            posts++
            if (!up) return RelayHttp.Reply.Failed
            return RelayHttp.Reply.Ok(
                RelayWire.answer(RelayWire.Answer(rank, handoff, hosts, 77, "Fiesta", "h", "{\"v\":1}")),
            )
        }

        override suspend fun beacon(url: String): String? = beacons[url]
    }

    @Test
    fun theFirstFollowerTakesOverWhenTheHostHandsOff() = runTest {
        val http = FakeHttp()
        val follower = RelayFollower("http://10.0.0.1:8080/s/tok123", "leo", http, clock = { currentTime })
        http.handoff = true
        val t = follower.run()!!
        assertEquals("tok123", t.token)
        assertEquals("{\"v\":1}", t.snapshot)
        assertEquals(77, t.since)
        assertEquals(emptyList<String>(), t.next)
    }

    @Test
    fun withoutTheHostsSignalNobodyTakesOver() = runTest {
        val http = FakeHttp()
        http.hosts = listOf("10.0.0.2", "10.0.0.3")
        var calls = 0
        val wrapped = object : RelayHttp by http {
            override fun post(url: String, body: String): RelayHttp.Reply {
                // El anfitrión deja de contestar sin avisar (Wi-Fi saturada, dormida o caído).
                if (++calls > 2) http.up = false
                return http.post(url, body)
            }
        }
        val follower = RelayFollower("http://10.0.0.1:8080/s/tok123", "leo", wrapped, clock = { currentTime })
        assertNull(withTimeoutOrNull(10 * 60_000L) { follower.run() })
        // Sigue preguntando: si el anfitrión vuelve, todo sigue como estaba.
        assertTrue(calls > 100)
    }

    @Test
    fun aSignalHeardBeforeTheHostLeavesIsEnough() = runTest {
        val http = FakeHttp()
        var calls = 0
        val wrapped = object : RelayHttp by http {
            override fun post(url: String, body: String): RelayHttp.Reply {
                calls++
                if (calls == 2) http.handoff = true
                if (calls > 2) http.up = false
                return http.post(url, body)
            }
        }
        assertNotNull(RelayFollower("http://10.0.0.1:8080/s/tok123", "leo", wrapped, clock = { currentTime }).run())
    }

    @Test
    fun theSecondFollowerMovesToTheFirstInsteadOfTakingOver() = runTest {
        val http = FakeHttp()
        http.rank = 2
        http.hosts = listOf("10.0.0.2", "10.0.0.3")
        val asked = mutableListOf<String>()
        val wrapped = object : RelayHttp by http {
            override fun post(url: String, body: String): RelayHttp.Reply {
                asked += url
                if (url.startsWith("http://10.0.0.1")) {
                    if (asked.size == 1) return http.post(url, body)
                    // El anfitrión se va y el primero ya ha tomado el relevo.
                    http.beacons["http://10.0.0.2:8080/sendo"] = "{\"n\":\"Fiesta\",\"p\":\"/s/tok123\",\"t\":77}"
                    return RelayHttp.Reply.Failed
                }
                // En el nuevo servidor pasa a ser el primero; ese también se va.
                http.rank = 1
                http.handoff = true
                http.hosts = listOf("10.0.0.3")
                return http.post(url, body)
            }
        }
        val t = RelayFollower("http://10.0.0.1:8080/s/tok123", "leo", wrapped, clock = { currentTime }).run()
        assertNotNull(t)
        assertTrue(asked.any { it.startsWith("http://10.0.0.2:8080/relevo/tok123") })
    }

    @Test
    fun aServerWithoutRelayStopsTheFollower() = runTest {
        val http = object : RelayHttp {
            override fun post(url: String, body: String) = RelayHttp.Reply.NotFound

            override suspend fun beacon(url: String): String? = null
        }
        assertNull(RelayFollower("http://10.0.0.1:8080/s/tok123", "leo", http).run())
    }

    @Test
    fun aLinkWithoutPortGoesToPort80AndNeverToMinusOne() = runTest {
        val asked = mutableListOf<String>()
        val http = object : RelayHttp {
            override fun post(url: String, body: String): RelayHttp.Reply {
                asked += url
                return RelayHttp.Reply.NotFound
            }

            override suspend fun beacon(url: String): String? = null
        }
        assertNull(RelayFollower("http://192.168.43.1/s/tok123#pase=k", "leo", http).run())
        assertEquals(listOf("http://192.168.43.1:80/relevo/tok123"), asked)
    }
}
