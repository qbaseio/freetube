package io.qbase.freetube.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class ChunkedHttpDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = RangeServer()
    private val data = Random(1).nextBytes(250_000)
    private val downloader = ChunkedHttpDownloader(OkHttpClient(), Dispatchers.IO, chunkBytes = 100_000, retryDelayMs = 1)

    @After fun tearDown() = server.close()

    @Test
    fun `downloads in ranged chunks`() = runBlocking {
        server.files["/v"] = data
        val target = tmp.root.resolve("v.part")
        val progress = mutableListOf<Pair<Long, Long>>()
        val total = downloader.download(server.url("/v"), target) { done, t -> progress += done to t }

        assertEquals(250_000L, total)
        assertArrayEquals(data, target.readBytes())
        assertEquals(listOf("/v 0-99999", "/v 100000-199999", "/v 200000-299999"), server.requests)
        assertEquals(250_000L to 250_000L, progress.last())
    }

    @Test
    fun `a dropped connection is retried on a fresh one`() = runBlocking {
        server.files["/v"] = data
        server.dropConnections.set(2)
        val target = tmp.root.resolve("v.part")
        assertEquals(250_000L, downloader.download(server.url("/v"), target))
        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun `a connection that keeps dropping fails as a network error`() = runBlocking {
        server.files["/v"] = data
        server.dropConnections.set(Int.MAX_VALUE)
        try {
            downloader.download(server.url("/v"), tmp.root.resolve("v.part"))
            fail("expected an IOException")
        } catch (e: IOException) {
            assertTrue("not an HTTP error: $e", e !is DownloadHttpException && e !is UrlExpiredException)
        }
        // OkHttp adds its own silent retries, so only a lower bound on the attempts is ours.
        assertTrue(server.requests.size > ChunkedHttpDownloader.MAX_CONNECTION_RETRIES)
    }

    @Test
    fun `cancelling ends a stalled transfer at once`() = runBlocking {
        server.files["/v"] = data
        server.stallBodies = true
        // The client's read timeout is far longer than the cancellation must take.
        val slow = ChunkedHttpDownloader(OkHttpClient.Builder().readTimeout(1, TimeUnit.MINUTES).build(), Dispatchers.IO)
        val started = System.nanoTime()
        val result = withTimeoutOrNull(300) { slow.download(server.url("/v"), tmp.root.resolve("v.part")) }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(null, result)
        assertTrue("took $elapsedMs ms", elapsedMs < 2_000)
    }

    @Test
    fun `resumes from the bytes already on disk`() = runBlocking {
        server.files["/v"] = data
        val target = tmp.root.resolve("v.part").apply { writeBytes(data.copyOf(123_456)) }
        downloader.download(server.url("/v"), target)

        assertArrayEquals(data, target.readBytes())
        assertEquals("/v 123456-223455", server.requests.first())
    }

    @Test
    fun `a complete file with known size needs no request`() = runBlocking {
        val target = tmp.root.resolve("v.part").apply { writeBytes(data) }
        assertEquals(250_000L, downloader.download(server.url("/v"), target, knownTotal = 250_000))
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `a complete file of unknown size is confirmed by 416`() = runBlocking {
        server.files["/v"] = data
        val target = tmp.root.resolve("v.part").apply { writeBytes(data) }
        assertEquals(250_000L, downloader.download(server.url("/v"), target))
        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun `a file longer than the stream starts over`() = runBlocking {
        server.files["/v"] = data
        val target = tmp.root.resolve("v.part").apply { writeBytes(ByteArray(300_000)) }
        downloader.download(server.url("/v"), target, knownTotal = 250_000)
        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun `server ignoring ranges sends the whole file`() = runBlocking {
        server.files["/v"] = data
        server.ignoreRanges = true
        val target = tmp.root.resolve("v.part").apply { writeBytes(data.copyOf(1000)) }
        downloader.download(server.url("/v"), target)
        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun `403 means the url expired`() = runBlocking {
        server.statusOverride["/v"] = 403
        try {
            downloader.download(server.url("/v"), tmp.root.resolve("v.part"))
            fail("expected UrlExpiredException")
        } catch (e: UrlExpiredException) {
            assertEquals(403, e.code)
        }
    }

    @Test
    fun `server errors are retried, then reported`() = runBlocking {
        server.statusOverride["/v"] = 503
        try {
            downloader.download(server.url("/v"), tmp.root.resolve("v.part"))
            fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("HTTP 503", e.message)
        }
        assertEquals(1 + ChunkedHttpDownloader.MAX_SERVER_RETRIES, server.requests.size)
    }

    @Test
    fun `parses content range headers`() {
        val parse = ChunkedHttpDownloader::parseContentRange
        assertEquals(ChunkedHttpDownloader.ContentRange(0, 99, 1234), parse("bytes 0-99/1234"))
        assertEquals(ChunkedHttpDownloader.ContentRange(5, 9, null), parse("bytes 5-9/*"))
        assertEquals(ChunkedHttpDownloader.ContentRange(-1, null, 1234), parse("bytes */1234"))
        assertEquals(null, parse("items 0-1/2"))
        assertEquals(null, parse(null))
    }
}
