package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.Kiosk
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.SearchFilter
import io.qbase.freetube.core.network.BotCheckCookies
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
    private val extractor = YoutubeExtractor(OkHttpNewPipeDownloader(OkHttpClient(), BotCheckCookies()), Dispatchers.IO)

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

    @Test
    fun `live kiosk has videos and a second page`() = runTest {
        val first = extractor.kiosk(Kiosk.LIVE, null)
        assertTrue(first.items.isNotEmpty())
        val next = first.next ?: return@runTest
        assertTrue(extractor.kiosk(Kiosk.LIVE, next).items.isNotEmpty())
    }

    @Test
    fun `every kiosk has videos`() = runTest {
        for (kiosk in Kiosk.entries) {
            assertTrue("$kiosk is empty", extractor.kiosk(kiosk, null).items.any { it is ListItem.Video })
        }
        for (kiosk in listOf(Kiosk.TRAILERS, Kiosk.PODCASTS)) {
            val next = extractor.kiosk(kiosk, null).next ?: continue
            assertTrue("$kiosk has an empty second page", extractor.kiosk(kiosk, next).items.isNotEmpty())
        }
    }

    @Test
    fun `search pages and filters`() = runTest {
        val videos = extractor.search("kotlin", SearchFilter.VIDEOS, null)
        assertTrue(videos.items.isNotEmpty())
        assertTrue(videos.items.all { it is ListItem.Video })
        assertTrue(extractor.search("kotlin", SearchFilter.VIDEOS, videos.next!!).items.isNotEmpty())
        assertTrue(extractor.search("kotlin", SearchFilter.CHANNELS, null).items.any { it is ListItem.Channel })
        assertTrue(extractor.searchSuggestions("kotlin").isNotEmpty())
    }

    @Test
    fun `channel with tabs`() = runTest {
        val channel = extractor.channel("https://www.youtube.com/@YouTube")
        assertTrue(channel.tabs.isNotEmpty())
        assertTrue(extractor.channelTab(channel.tabs.first(), null).items.isNotEmpty())
    }

    @Test
    fun `playlist header and second page`() = runTest {
        // A large, long-lived public playlist (YouTube's "Popular Music Videos").
        val playlist = extractor.playlist("https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI")
        assertTrue(playlist.name.isNotBlank())
        assertTrue(playlist.firstPage.items.isNotEmpty())
        playlist.firstPage.next?.let { assertTrue(extractor.playlistPage(playlist.url, it).items.isNotEmpty()) }
    }
}
