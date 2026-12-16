package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.network.OkHttpNewPipeDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * Talks to the real YouTube. Skipped unless run with `./gradlew testDebugUnitTest -Pfreetube.networkTests=true`.
 * A failure means YouTube changed something and NewPipeExtractor needs an update (DESIGN.md §11).
 */
class YoutubeExtractorSmokeTest {
    private val extractor = YoutubeExtractor(OkHttpNewPipeDownloader(OkHttpClient()), Dispatchers.IO)

    @Before
    fun setUp() {
        assumeTrue(System.getProperty("freetube.networkTests") == "true")
        extractor.init(Locale.US)
    }

    @Test
    fun `resolves a well-known video with separate video and audio streams`() = runTest {
        val detail = extractor.getVideoDetail("jNQXAC9IVRw") // "Me at the zoo"

        assertEquals("jNQXAC9IVRw", detail.summary.id)
        assertTrue(detail.summary.title.isNotBlank())
        assertTrue("no video-only streams", detail.streams.videoOnly.isNotEmpty())
        assertTrue("no audio-only streams", detail.streams.audioOnly.isNotEmpty())
        assertTrue(detail.streams.expiresAtEpochMs > System.currentTimeMillis())
    }
}
