package io.qbase.freetube.core.network

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

class OkHttpNewPipeDownloaderTest {
    private val server = MockWebServer()
    private val botCheckCookies = BotCheckCookies()
    private val downloader = OkHttpNewPipeDownloader(OkHttpClient(), botCheckCookies)

    @Before fun setUp() = server.start()
    @After fun tearDown() = server.close()

    @Test
    fun `GET sends app User-Agent and request headers, returns response`() {
        server.enqueue(MockResponse.Builder().code(200).addHeader("X-Test", "yes").body("hello").build())

        val response = downloader.execute(
            Request.newBuilder()
                .get(server.url("/page").toString())
                .setHeader("Accept-Language", "en-US")
                .build(),
        )

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals(USER_AGENT, recorded.headers["User-Agent"])
        assertEquals("en-US", recorded.headers["Accept-Language"])
        assertEquals(200, response.responseCode())
        assertEquals("hello", response.responseBody())
        assertEquals("yes", response.getHeader("X-Test"))
        assertEquals(server.url("/page").toString(), response.latestUrl())
    }

    @Test
    fun `request headers override the default User-Agent`() {
        server.enqueue(MockResponse.Builder().code(200).build())

        downloader.execute(
            Request.newBuilder()
                .get(server.url("/").toString())
                .setHeader("User-Agent", "custom")
                .build(),
        )

        assertEquals(listOf("custom"), server.takeRequest().headers.values("User-Agent"))
    }

    @Test
    fun `POST sends body`() {
        server.enqueue(MockResponse.Builder().code(200).body("{}").build())

        downloader.execute(
            Request.newBuilder().post(server.url("/api").toString(), "payload".toByteArray()).build(),
        )

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("payload", recorded.body?.utf8())
    }

    @Test
    fun `HTTP 429 throws ReCaptchaException`() {
        server.enqueue(MockResponse.Builder().code(429).build())

        val e = assertThrows(ReCaptchaException::class.java) {
            downloader.execute(Request.newBuilder().get(server.url("/").toString()).build())
        }
        // Not Google's challenge page (a local server): the check opens YouTube instead.
        assertEquals(BotCheck.FALLBACK_URL, e.url)
    }

    @Test
    fun `solved bot check cookies go only to YouTube`() {
        botCheckCookies.value = "GOOGLE_ABUSE_EXEMPTION=x"
        server.enqueue(MockResponse.Builder().code(200).build())

        downloader.execute(Request.newBuilder().get(server.url("/").toString()).setHeader("Cookie", "a=1").build())

        assertEquals(listOf("a=1"), server.takeRequest().headers.values("Cookie"))
    }
}
