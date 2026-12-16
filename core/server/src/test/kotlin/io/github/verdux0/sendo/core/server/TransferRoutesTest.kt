package io.github.verdux0.sendo.core.server

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryFile(
    override val name: String,
    private val bytes: ByteArray,
    override val mime: String = "application/octet-stream",
) : ServedFile {
    override val size: Long get() = bytes.size.toLong()

    override fun openAt(offset: Long): InputStream =
        ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
}

class TransferRoutesTest {
    private val data = ByteArray(1_000_000) { (it % 251).toByte() }
    private var now = 0L
    private var free = 10L * UploadPolicy.GIB
    private val events = CopyOnWriteArrayList<ServerEvent>()
    private val registry = ShareRegistry(ttlMillis = 15 * 60_000L, clock = { now })
    private val uploadDir = Files.createTempDirectory("sendo-subidas").toFile()
    private val library = SharedLibrary(UploadPolicy(uploadDir, maxFileBytes = 100_000))
    private val context = TransferContext(registry, library, freeBytes = { free }) { events.add(it) }
    private val share = registry.create()
    private val video = library.add(InMemoryFile("Vídeo de Ana.mp4", data, "video/mp4"))
    private val t = share.token

    @Test
    fun galleryOpensAndListsFiles() = testApplication {
        application { transferModule(context) }
        val page = client.get("/s/$t")
        assertEquals(HttpStatusCode.OK, page.status)
        assertTrue(events.contains(ServerEvent.PeerOpened))
        val list = client.get("/api/files/$t").bodyAsText()
        assertTrue(list, list.contains("\"name\":\"Vídeo de Ana.mp4\""))
        assertTrue(list, list.contains("\"id\":\"${video.id}\""))
        assertTrue(list, list.contains("\"kind\":\"video\""))
    }

    @Test
    fun filesAddedLaterAppearInTheList() = testApplication {
        application { transferModule(context) }
        library.add(InMemoryFile("tarde.pdf", ByteArray(10), "application/pdf"))
        assertTrue(client.get("/api/files/$t").bodyAsText().contains("tarde.pdf"))
    }

    @Test
    fun fullDownloadReturnsFileAndCompletes() = testApplication {
        application { transferModule(context) }
        val response = client.get("/d/$t/${video.id}")
        assertEquals(HttpStatusCode.OK, response.status)
        assertArrayEquals(data, response.bodyAsBytes())
        assertEquals("video/mp4", response.headers[HttpHeaders.ContentType])
        val disposition = response.headers[HttpHeaders.ContentDisposition]!!
        assertTrue(disposition, disposition.startsWith("attachment;"))
        assertTrue(disposition, disposition.contains("filename*=UTF-8''V%C3%ADdeo%20de%20Ana.mp4"))
        assertTrue(events.contains(ServerEvent.Completed(video.id)))
    }

    @Test
    fun inlineThumbnailDoesNotCount() = testApplication {
        application { transferModule(context) }
        val response = client.get("/d/$t/${video.id}?inline=1")
        assertEquals(1_000_000, response.bodyAsBytes().size)
        assertTrue(response.headers[HttpHeaders.ContentDisposition]!!.startsWith("inline;"))
        assertTrue(events.none { it is ServerEvent.Completed || it is ServerEvent.Progress })
    }

    @Test
    fun pagesAndScriptsAreNeverShownInsideTheServer() = testApplication {
        application { transferModule(context) }
        val html = library.add(InMemoryFile("hola.html", "<script>alert(1)</script>".toByteArray(), "text/html"))
        val svg = library.add(InMemoryFile("dibujo.svg", "<svg/>".toByteArray(), "image/svg+xml"))
        for (item in listOf(html, svg)) {
            val response = client.get("/d/$t/${item.id}?inline=1")
            assertTrue(response.headers[HttpHeaders.ContentDisposition]!!.startsWith("attachment;"))
            assertEquals("nosniff", response.headers[NOSNIFF_HEADER])
        }
        val photo = library.add(InMemoryFile("foto.jpg", ByteArray(10), "image/jpeg"))
        val shown = client.get("/d/$t/${photo.id}?inline=1")
        assertTrue(shown.headers[HttpHeaders.ContentDisposition]!!.startsWith("inline;"))
        assertEquals("nosniff", shown.headers[NOSNIFF_HEADER])
    }

    @Test
    fun koloboksAreServedButNothingElse() = testApplication {
        application { transferModule(context) }
        val gif = client.get("/k/$t/big_standart/smile.gif")
        assertEquals(HttpStatusCode.OK, gif.status)
        assertEquals("image/gif", gif.headers[HttpHeaders.ContentType])
        assertEquals("GIF89a", String(gif.bodyAsBytes().copyOf(6), Charsets.US_ASCII))
        assertEquals(HttpStatusCode.OK, client.get("/k/$t/midi_standart/acute.gif").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/k/$t/big_standart/no-existe.gif").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/k/$t/otra/smile.gif").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/k/$t/big_standart/..%2F..%2Fsendo.html").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/k/$t/big_standart/PERMISO.md").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/k/otro-token/big_standart/smile.gif").status)
    }

    @Test
    fun thumbnailsAreSmallCachedAndOnlyForPhotosAndVideos() = testApplication {
        var made = 0
        val thumbs = Thumbnails {
            made++
            byteArrayOf(1, 2, 3)
        }
        val withThumbs = TransferContext(registry, library, thumbnails = thumbs) {}
        application { transferModule(withThumbs) }
        val pdf = library.add(InMemoryFile("nota.pdf", ByteArray(10), "application/pdf"))
        val first = client.get("/t/$t/${video.id}")
        assertEquals(HttpStatusCode.OK, first.status)
        assertEquals("image/jpeg", first.headers[HttpHeaders.ContentType])
        assertArrayEquals(byteArrayOf(1, 2, 3), first.bodyAsBytes())
        client.get("/t/$t/${video.id}")
        assertEquals("la segunda vez sale de la caché", 1, made)
        assertEquals(HttpStatusCode.NotFound, client.get("/t/$t/${pdf.id}").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/t/$t/nada").status)
    }

    @Test
    fun automaticNamesAreMarkedInTheList() = testApplication {
        application { transferModule(context) }
        library.add(InMemoryFile("IMG_20261214_123456.jpg", ByteArray(10), "image/jpeg"))
        val list = client.get("/api/files/$t").bodyAsText()
        assertTrue(
            list,
            list.contains("\"name\":\"IMG_20261214_123456.jpg\",\"size\":10,\"mime\":\"image/jpeg\",\"kind\":\"foto\""),
        )
        assertTrue(list, list.contains("\"auto\":true"))
        assertTrue("«Vídeo de Ana» lo escribió alguien", list.substringBefore("IMG_").contains("\"auto\"").not())
    }

    @Test
    fun rangeRequestReturnsPartialContent() = testApplication {
        application { transferModule(context) }
        val response = client.get("/d/$t/${video.id}") { header(HttpHeaders.Range, "bytes=1000-1999") }
        assertEquals(HttpStatusCode.PartialContent, response.status)
        assertArrayEquals(data.copyOfRange(1000, 2000), response.bodyAsBytes())
        assertTrue(events.none { it is ServerEvent.Completed })
    }

    @Test
    fun resumedDownloadFromTheMiddleCompletes() = testApplication {
        application { transferModule(context) }
        val response = client.get("/d/$t/${video.id}") { header(HttpHeaders.Range, "bytes=500000-") }
        assertEquals(HttpStatusCode.PartialContent, response.status)
        assertEquals(500_000, response.bodyAsBytes().size)
        assertTrue(events.contains(ServerEvent.Completed(video.id)))
    }

    @Test
    fun zipContainsEveryFile() = testApplication {
        application { transferModule(context) }
        library.add(InMemoryFile("nota.txt", "hola".toByteArray(), "text/plain"))
        library.add(InMemoryFile("nota.txt", "otra".toByteArray(), "text/plain"))
        val response = client.get("/zip/$t")
        assertEquals(HttpStatusCode.OK, response.status)
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(response.bodyAsBytes())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        assertEquals(listOf("Vídeo de Ana.mp4", "nota.txt", "nota (2).txt"), entries.keys.toList())
        assertArrayEquals(data, entries["Vídeo de Ana.mp4"])
        assertEquals("otra", String(entries["nota (2).txt"]!!))
        assertTrue(events.contains(ServerEvent.ZipCompleted))
    }

    @Test
    fun uploadsAreRefusedUntilTheOwnerAllowsThem() = testApplication {
        application { transferModule(context) }
        val refused = client.post("/u/$t?name=a.txt&nick=neo") { setBody("hola".toByteArray()) }
        assertEquals(HttpStatusCode.Forbidden, refused.status)
        assertEquals(1, library.items.value.size)
    }

    @Test
    fun visitorUploadIsStoredWithItsAuthor() = testApplication {
        application { transferModule(context) }
        library.setUploadsAllowed(true)
        val response = client.post("/u/$t?name=..%2F..%2Fsecreto.txt&nick=%20Trinity%20") {
            header(HttpHeaders.ContentType, "text/plain")
            setBody("hola".toByteArray())
        }
        assertEquals(HttpStatusCode.Created, response.status)
        val item = library.items.value.last()
        assertEquals("secreto.txt", item.file.name)
        assertEquals(Owner.Visitor("Trinity"), item.owner)
        assertEquals("text/plain", item.file.mime)
        assertEquals(uploadDir, (item.file as UploadedFile).file.parentFile)
        assertTrue(events.contains(ServerEvent.Uploaded(item.id)))
        val list = client.get("/api/files/$t").bodyAsText()
        assertTrue(list, list.contains("\"ownerName\":\"Trinity\""))
        assertEquals("hola", client.get("/d/$t/${item.id}").bodyAsText())
    }

    @Test
    fun withThePassTheUploadBelongsToThatPerson() = testApplication {
        val extras = ServerExtras(
            passOf = { key -> if (key == "clave-de-ana") PassRef("id-ana", "ana") else null },
            hostPass = { PassRef("id-dueno", "verdu") },
        )
        val ctx = TransferContext(registry, library, freeBytes = { free }, extras = extras) { events.add(it) }
        application { transferModule(ctx) }
        library.setUploadsAllowed(true)
        // Escribe otro nickname, pero el pase dice quién es.
        client.post("/u/$t?name=IMG_0001.jpg&nick=otra") {
            header("X-Sendo-Pase", "clave-de-ana")
            setBody("x".toByteArray())
        }
        assertEquals(Owner.Visitor("ana", "id-ana"), library.items.value.last().owner)
        // Una clave que no existe no da autoría: se queda el nickname escrito, sin id.
        client.post("/u/$t?name=b.txt&nick=neo") {
            header("X-Sendo-Pase", "inventada")
            setBody("x".toByteArray())
        }
        assertEquals(Owner.Visitor("neo"), library.items.value.last().owner)
        val list = client.get("/api/files/$t").bodyAsText()
        assertTrue(list, list.contains("\"label\":\"foto-1\""))
        assertTrue(list, list.contains("\"byId\":\"id-ana\""))
        assertTrue(list, list.contains("\"byId\":\"id-dueno\""))
    }

    @Test
    fun labelsAreShortStableAndNeverReused() {
        val lib = SharedLibrary()
        val a = lib.add(InMemoryFile("IMG_1.jpg", data, "image/jpeg"))
        val b = lib.add(InMemoryFile("IMG_2.jpg", data, "image/jpeg"))
        val c = lib.add(InMemoryFile("informe.pdf", data, "application/pdf"))
        assertEquals(listOf("foto-1", "foto-2", "doc-1"), listOf(a.label, b.label, c.label))
        lib.remove(b.id)
        assertEquals("foto-3", lib.add(InMemoryFile("IMG_3.jpg", data, "image/jpeg")).label)
    }

    @Test
    fun uploadLimitsAreEnforced() = testApplication {
        application { transferModule(context) }
        library.setUploadsAllowed(true)
        val tooBig = client.post("/u/$t?name=g.bin&nick=neo") { setBody(ByteArray(100_001)) }
        assertEquals(HttpStatusCode.PayloadTooLarge, tooBig.status)
        free = 512L * UploadPolicy.MIB + 50_000
        val noSpace = client.post("/u/$t?name=p.bin&nick=neo") { setBody(ByteArray(100_000)) }
        assertEquals(HttpStatusCode.InsufficientStorage, noSpace.status)
        val noNick = client.post("/u/$t?name=p.bin&nick=%20") { setBody(ByteArray(10)) }
        assertEquals(HttpStatusCode.BadRequest, noNick.status)
        assertEquals(1, library.items.value.size)
        assertEquals(0, uploadDir.listFiles()!!.size)
    }

    @Test
    fun severalReceiversCanUseTheLinkUntilItExpires() = testApplication {
        application { transferModule(context) }
        assertEquals(HttpStatusCode.OK, client.get("/d/$t/${video.id}").status)
        assertEquals(HttpStatusCode.OK, client.get("/d/$t/${video.id}").status)
        now += 15 * 60_000L
        assertEquals(HttpStatusCode.Gone, client.get("/d/$t/${video.id}").status)
        assertEquals(HttpStatusCode.Gone, client.get("/s/$t").status)
        assertEquals(HttpStatusCode.Gone, client.get("/api/files/$t").status)
    }

    @Test
    fun unknownTokensIdsAndOtherPathsAre404() = testApplication {
        application { transferModule(context) }
        assertEquals(HttpStatusCode.NotFound, client.get("/d/inventado/${video.id}").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/d/$t/inventado").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/etc/passwd").status)
    }

    @Test
    fun beaconAnswersWithoutTokenOnlyWhenTheSessionGivesOne() = testApplication {
        application { transferModule(context) }
        assertEquals(HttpStatusCode.NotFound, client.get("/sendo").status)
    }

    @Test
    fun beaconSaysNamePathAndStart() = testApplication {
        val withBeacon = TransferContext(
            registry,
            library,
            extras = ServerExtras(beacon = { Beacon("Bar \"Ana\"", "/s/$t", 1234) }),
        ) { events.add(it) }
        application { transferModule(withBeacon) }
        val body = client.get("/sendo").bodyAsText()
        assertEquals("{\"n\":\"Bar \\\"Ana\\\"\",\"p\":\"/s/$t\",\"t\":1234}", body)
    }

    @Test
    fun onlyPagesFromTheLocalNetworkMayReadTheBeacon() = testApplication {
        val withBeacon = TransferContext(
            registry,
            library,
            extras = ServerExtras(beacon = { Beacon("Bar", "/s/$t", 1) }),
        ) { events.add(it) }
        application { transferModule(withBeacon) }
        val local = client.get("/sendo") { header(HttpHeaders.Origin, "http://192.168.1.20:8080") }
        assertEquals("http://192.168.1.20:8080", local.headers[HttpHeaders.AccessControlAllowOrigin])
        val web = client.get("/sendo") { header(HttpHeaders.Origin, "https://malo.example") }
        assertEquals(null, web.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun relayIsOffUnlessTheSessionAnswersAndRejectsLongBodies() = testApplication {
        val seen = mutableListOf<String>()
        val withRelay = TransferContext(
            registry,
            library,
            extras = ServerExtras(relay = { body, _ ->
                seen += body
                "{\"rank\":1}"
            }),
        ) { events.add(it) }
        application { transferModule(withRelay) }
        val ok = client.post("/relevo/$t") { setBody("{\"id\":\"x\"}") }
        assertEquals("{\"rank\":1}", ok.bodyAsText())
        assertEquals(listOf("{\"id\":\"x\"}"), seen)
        assertEquals(HttpStatusCode.NotFound, client.post("/relevo/$t") { setBody("x".repeat(5_000)) }.status)
        assertEquals(HttpStatusCode.NotFound, client.post("/relevo/otro") { setBody("{}") }.status)
    }

    @Test
    fun relayAnswers404ByDefault() = testApplication {
        application { transferModule(context) }
        assertEquals(HttpStatusCode.NotFound, client.post("/relevo/$t") { setBody("{}") }.status)
    }
}
