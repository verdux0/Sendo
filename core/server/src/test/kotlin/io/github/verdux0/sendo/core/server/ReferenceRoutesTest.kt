package io.github.verdux0.sendo.core.server

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReferenceRoutesTest {
    private var now = 0L
    private val registry = ShareRegistry(ttlMillis = null, clock = { now })
    private val library = SharedLibrary(UploadPolicy(Files.createTempDirectory("sendo-ref").toFile())).apply {
        setUploadsAllowed(true)
    }
    private val refs = References(clock = { now })
    private val context = TransferContext(registry, library, references = refs) {}
    private val t = registry.create().token
    private val me = "movil-de-ana-123"
    private val data = ByteArray(300_000) { (it % 241).toByte() }

    private suspend fun io.ktor.client.HttpClient.register(
        lines: String = "foto-0001\t${data.size}\timage/jpeg\tfoto.jpg",
    ) = post("/ref/$t?o=$me&nick=Ana") { setBody(lines) }

    @Test
    fun parsesTheListAndRejectsBadLines() {
        val ok = parseFiles("aaaa-bbbb\t10\ttext/plain\tnota.txt\ncccc-dddd\t\tx\tsin tamaño")!!
        assertEquals(listOf("aaaa-bbbb", "cccc-dddd"), ok.map { it.fileId })
        assertNull(ok[1].size)
        assertEquals("application/octet-stream", ok[1].mime)
        assertNull(parseFiles("corto\t1\ta/b\tx"))
        assertNull(parseFiles("aaaa-bbbb\t-5\ta/b\tx"))
        assertNull(parseFiles(""))
    }

    @Test
    fun sharingAddsOnlyTheReferenceAndAgainDoesNotDuplicate() = testApplication {
        application { transferModule(context) }
        val first = client.register()
        assertEquals(HttpStatusCode.OK, first.status)
        // Sin ip/port no hay directo.
        assertEquals("{\"direct\":false}", first.bodyAsText())
        client.register()
        assertEquals(1, library.items.value.size)
        val item = library.items.value.single()
        assertTrue(item.file is RemoteFile)
        assertEquals(Owner.Visitor("Ana"), item.owner)
        val list = client.get("/api/files/$t").bodyAsText()
        assertTrue(list, list.contains("\"ref\":true"))
        assertTrue(list, list.contains("\"via\":\"servidor\""))
        assertFalse(list, list.contains("away"))
        // No se guarda nada en el servidor.
        assertEquals(0L, library.uploadedBytes())
    }

    @Test
    fun theAuthorIsThePassThatTheAppSendsNeverTheNickname() = testApplication {
        // «Ana» es el pase pase-ana; en el chat hay otra «Ana» renombrada que no es ella.
        val passes = mapOf("clave-de-ana" to PassRef("pase-ana", "Ana"))
        val withPasses = TransferContext(
            registry,
            library,
            references = refs,
            extras = ServerExtras(passOf = { passes[it] }),
        ) {}
        application { transferModule(withPasses) }
        client.post("/ref/$t?o=$me&nick=Ana") {
            header(PASS_HEADER, "clave-de-ana")
            setBody("foto-0001	10	image/jpeg	foto.jpg")
        }
        client.post("/ref/$t?o=otro-movil-456&nick=Ana") { setBody("nota-0002	10	text/plain	nota.txt") }
        val owners = library.items.value.associate { (it.file as RemoteFile).fileId to it.owner }
        assertEquals(Owner.Visitor("Ana", "pase-ana"), owners["foto-0001"])
        // Sin pase, solo el nickname: nunca el id de otra persona que se llame igual.
        assertEquals(Owner.Visitor("Ana"), owners["nota-0002"])
    }

    @Test
    fun withUploadsOffNobodyShares() = testApplication {
        application { transferModule(context) }
        library.setUploadsAllowed(false)
        assertEquals(HttpStatusCode.Forbidden, client.register().status)
    }

    @Test
    fun theFileGoesThroughTheServerWhenSomeoneDownloadsIt() = testApplication {
        application { transferModule(context) }
        client.register()
        val id = library.items.value.single().id
        coroutineScope {
            val download = async { client.get("/d/$t/$id") }
            val orders = client.get("/ref/$t/wait?o=$me").bodyAsText()
            assertTrue(orders, orders.contains("\"op\":\"push\""))
            assertTrue(orders, orders.contains("\"f\":\"foto-0001\""))
            val ticket = Regex("\"t\":\"([^\"]+)\"").find(orders)!!.groupValues[1]
            val pushed = client.post("/ref/$t/push/$ticket?o=$me") { setBody(data) }
            val response = download.await()
            assertEquals(HttpStatusCode.OK, response.status)
            assertArrayEquals(data, response.bodyAsBytes())
            assertEquals(HttpStatusCode.NoContent, pushed.status)
        }
    }

    @Test
    fun whenTheSharerLeavesItsFilesTurnGreyUntilItComesBack() = testApplication {
        application { transferModule(context) }
        client.register()
        val id = library.items.value.single().id
        client.post("/ref/$t/bye?o=$me")
        assertTrue(client.get("/api/files/$t").bodyAsText().contains("\"away\":true"))
        val gone = client.get("/d/$t/$id")
        assertEquals(HttpStatusCode.Conflict, gone.status)
        assertEquals("Ana se ha ido", gone.bodyAsText())
        // Sin despedirse también: deja de preguntar.
        client.register()
        assertFalse(client.get("/api/files/$t").bodyAsText().contains("away"))
        now += Sharer.GRACE_MILLIS + 1
        assertTrue(client.get("/api/files/$t").bodyAsText().contains("\"away\":true"))
        assertEquals(HttpStatusCode.NotFound, client.get("/zip/$t").status)
    }

    @Test
    fun aDirectAddressThatDoesNotAnswerIsNotUsed() = testApplication {
        application { transferModule(context) }
        // La IP de la petición en las pruebas es «localhost»: otra IP no se acepta nunca.
        val answer = client.post("/ref/$t?o=$me&nick=Ana&ip=10.0.0.99&port=9") {
            setBody("foto-0001\t10\timage/jpeg\tfoto.jpg")
        }
        assertEquals("{\"direct\":false}", answer.bodyAsText())
    }

    @Test
    fun unknownSharersAndTicketsAreRefused() = testApplication {
        application { transferModule(context) }
        assertEquals(HttpStatusCode.NotFound, client.get("/ref/$t/wait?o=nadie-nadie").status)
        client.register()
        assertEquals(HttpStatusCode.NotFound, client.post("/ref/$t/push/inventado?o=$me") { setBody("x") }.status)
        assertEquals(HttpStatusCode.NotFound, client.post("/ref/$t/ok/inventado?o=$me").status)
    }
}
