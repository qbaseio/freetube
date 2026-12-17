package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.ListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.Image.ResolutionLevel
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class InfoItemMapperTest {
    private fun image(url: String, width: Int) = Image(url, width * 9 / 16, width, ResolutionLevel.UNKNOWN)

    @Test
    fun `stream item maps to video with parsed id`() {
        val item = StreamInfoItem(0, "https://www.youtube.com/watch?v=jNQXAC9IVRw", "Me at the zoo", StreamType.VIDEO_STREAM).apply {
            uploaderName = "jawed"
            uploaderUrl = "https://www.youtube.com/channel/UC4QobU6STFB0P71PMvOGN5A"
            duration = 19
            viewCount = 451_000_000
            textualUploadDate = "20 years ago"
            thumbnails = listOf(image("small", 168), image("large", 720), image("huge", 1280))
        }

        val result = item.toListItem() as ListItem.Video
        with(result.video) {
            assertEquals("jNQXAC9IVRw", id)
            assertEquals("jawed", channelName)
            assertEquals(19L, durationSec)
            assertEquals("20 years ago", uploadedText)
            assertEquals("large", thumbnailUrl)
            assertEquals(false, isLive)
        }
        assertEquals(item.url, result.url)
    }

    @Test
    fun `unknown counts and durations become null`() {
        val item = StreamInfoItem(0, "https://youtu.be/jNQXAC9IVRw", "x", StreamType.LIVE_STREAM).apply {
            duration = -1
            viewCount = -1
        }
        val video = (item.toListItem() as ListItem.Video).video
        assertNull(video.durationSec)
        assertNull(video.viewCount)
        assertTrue(video.isLive)
    }

    @Test
    fun `stream item without a video id is skipped`() {
        assertNull(StreamInfoItem(0, "https://example.com/nope", "x", StreamType.VIDEO_STREAM).toListItem())
    }

    @Test
    fun `channel item maps`() {
        val item = ChannelInfoItem(0, "https://www.youtube.com/@YouTube", "YouTube").apply {
            subscriberCount = 46_900_000
            streamCount = -1
            isVerified = true
        }
        val channel = (item.toListItem() as ListItem.Channel).channel
        assertEquals("YouTube", channel.name)
        assertEquals(46_900_000L, channel.subscriberCount)
        assertNull(channel.videoCount)
        assertTrue(channel.isVerified)
    }

    @Test
    fun `playlist item maps`() {
        val item = PlaylistInfoItem(0, "https://www.youtube.com/playlist?list=PL1", "Mix").apply {
            uploaderName = "Someone"
            streamCount = 12
        }
        val playlist = (item.toListItem() as ListItem.Playlist).playlist
        assertEquals("Mix", playlist.name)
        assertEquals(12L, playlist.videoCount)
        assertEquals("https://www.youtube.com/playlist?list=PL1", item.toListItem()!!.url)
    }

    @Test
    fun `bestUrl prefers largest within limit, then smallest known`() {
        val images = listOf(image("a", 120), image("b", 480), image("c", 1280))
        assertEquals("b", images.bestUrl(maxWidth = 720))
        assertEquals("a", images.bestUrl(maxWidth = 60))
        assertEquals("c", images.bestUrl())
        assertNull(emptyList<Image>().bestUrl())
    }
}
