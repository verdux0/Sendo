package io.github.verdux0.sendo.core.server

import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRoutesTest {
    private val registry = ShareRegistry(ttlMillis = null)
    private val main = SharedLibrary()
    private val fotos = SharedLibrary().also { it.add(InMemoryFile("fiesta.jpg", ByteArray(5), "image/jpeg")) }
    private val received = CopyOnWriteArrayList<String>()

    /** Eco: responde a cada mensaje con el mismo texto, como haría el chat. */
    private val echo = object : ChatGateway {
        override fun open(send: (String) -> Boolean, close: () -> Unit): ChatConnection = object : ChatConnection {
            override fun receive(text: String) {
                received += text
                send("eco:$text")
            }

            override fun closed() {
                received += "cerrada"
            }
        }
    }

    private val extras = ServerExtras(
        chat = echo,
        roomLibrary = { if (it == "fotos") fotos else null },
        joinInfo = { JoinInfo("Sendo-AB12", "k7mq-<b>", "<svg>wifi</svg>", "<svg>link</svg>", "http://x/s/t") },
        qrSvg = { "<svg>$it</svg>" },
        directory = {
            Directory(listOf(PeerServer("Casa \"Leo\"", "http://10.0.0.9:8080/s/abc")), "http://10.0.0.9:8080/s/abc")
        },
    )
    private val context = TransferContext(registry, main, extras = extras, ports = listOf(8080, 8081)) {}
    private val t = registry.create().token

    @Test
    fun entryIsTheChatAppWhenThereIsChat() = testApplication {
        application { transferModule(context) }
        val page = client.get("/s/$t").bodyAsText()
        assertTrue(page.contains("'$t'"))
        assertTrue(page.contains("/ws/"))
        // La página busca al heredero en los mismos puertos que el servidor, sin lista propia.
        assertTrue(page.contains("RELAY_PORTS = [8080,8081]"))
        assertFalse(page.contains("{{"))
        val gallery = client.get("/g/$t?sala=fotos").bodyAsText()
        assertTrue(gallery.contains("archivos compartidos"))
    }

    @Test
    fun roomLibrariesAreSeparate() = testApplication {
        application { transferModule(context) }
        assertTrue(client.get("/api/files/$t?sala=fotos").bodyAsText().contains("fiesta.jpg"))
        assertFalse(client.get("/api/files/$t").bodyAsText().contains("fiesta.jpg"))
        assertEquals(HttpStatusCode.NotFound, client.get("/api/files/$t?sala=nada").status)
        val id = fotos.items.value.single().id
        assertEquals(5, client.get("/d/$t/$id?sala=fotos").bodyAsBytes().size)
        assertEquals(HttpStatusCode.NotFound, client.get("/d/$t/$id").status)
    }

    @Test
    fun websocketPassesTextBothWays() = testApplication {
        application { transferModule(context) }
        val ws = createClient { install(WebSockets) }
        ws.webSocket("/ws/$t") {
            outgoing.send(Frame.Text("hola"))
            val reply = incoming.receive() as Frame.Text
            assertEquals("eco:hola", reply.readText())
        }
        assertTrue(received.contains("hola"))
    }

    @Test
    fun websocketWithWrongTokenIsRefused() = testApplication {
        application { transferModule(context) }
        val ws = createClient { install(WebSockets) }
        ws.webSocket("/ws/inventado") {
            assertTrue(incoming.receiveCatching().getOrNull() !is Frame.Text)
        }
        assertTrue(received.isEmpty())
    }

    @Test
    fun websocketFromAnotherSiteIsRefused() = testApplication {
        application { transferModule(context) }
        val ws = createClient { install(WebSockets) }
        ws.webSocket("/ws/$t", request = { header(HttpHeaders.Origin, "https://malo.example") }) {
            assertTrue(incoming.receiveCatching().getOrNull() !is Frame.Text)
        }
        assertTrue(received.isEmpty())
    }

    @Test
    fun websocketFromTheServerPageIsAccepted() = testApplication {
        application { transferModule(context) }
        val ws = createClient { install(WebSockets) }
        ws.webSocket("/ws/$t", request = {
            header(HttpHeaders.Origin, "http://192.168.1.2:8080")
            header(HttpHeaders.Host, "192.168.1.2:8080")
        }) {
            outgoing.send(Frame.Text("hola"))
            assertEquals("eco:hola", (incoming.receive() as Frame.Text).readText())
        }
        assertEquals(listOf("hola"), received.toList())
    }

    @Test
    fun helpPagesEscapeNetworkData() = testApplication {
        application { transferModule(context) }
        val join = client.get("/ayuda/$t/unirse").bodyAsText()
        assertTrue(join.contains("<svg>wifi</svg>"))
        assertTrue(join.contains("k7mq-&lt;b&gt;"))
        assertEquals(HttpStatusCode.OK, client.get("/ayuda/$t/lento").status)
        assertEquals(HttpStatusCode.OK, client.get("/ayuda/$t/salas").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/ayuda/$t/otra").status)
    }

    @Test
    fun speedTestSendsAndReceives() = testApplication {
        application { transferModule(context) }
        assertEquals(1024 * 1024, client.get("/speed/$t/down?mb=1").bodyAsBytes().size)
        val up = client.post("/speed/$t/up") { setBody(ByteArray(300_000)) }.bodyAsText()
        assertEquals("{\"bytes\":300000}", up)
    }

    @Test
    fun roomQrPointsToThisServerWithTheRoomAndInvite() = testApplication {
        application { transferModule(context) }
        assertEquals("<svg>http://x/s/t#sala=fotos</svg>", client.get("/qr/$t?sala=fotos").bodyAsText())
        assertEquals(
            "<svg>http://x/s/t#sala=m%C3%BAsica&inv=Abc_def-123</svg>",
            client.get("/qr/$t?sala=m%C3%BAsica&inv=Abc_def-123").bodyAsText(),
        )
        assertEquals(HttpStatusCode.NotFound, client.get("/qr/$t?sala=<b>").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/qr/$t").status)
        val download = client.get("/qr/$t?sala=fotos&descargar=1")
        assertTrue(download.headers["Content-Disposition"]!!.contains("attachment"))
    }

    @Test
    fun directoryListsOtherServersEscaped() = testApplication {
        application { transferModule(context) }
        val json = client.get("/api/servidores/$t").bodyAsText()
        assertEquals(
            "{\"peers\":[{\"name\":\"Casa \\\"Leo\\\"\",\"link\":\"http://10.0.0.9:8080/s/abc\"}]," +
                "\"help\":\"http://10.0.0.9:8080/s/abc\"}",
            json,
        )
    }
}
