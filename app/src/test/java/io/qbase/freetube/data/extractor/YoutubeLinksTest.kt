package io.qbase.freetube.data.extractor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import io.qbase.freetube.core.model.LinkTarget
import org.junit.Test

class YoutubeLinksTest {
    private val id = "jNQXAC9IVRw"

    @Test fun `bare id`() = assertEquals(id, YoutubeLinks.parseVideoId(id))
    @Test fun `bare id with whitespace`() = assertEquals(id, YoutubeLinks.parseVideoId("  $id\n"))
    @Test fun `watch url`() = assertEquals(id, YoutubeLinks.parseVideoId("https://www.youtube.com/watch?v=$id&t=10s"))
    @Test fun `mobile url`() = assertEquals(id, YoutubeLinks.parseVideoId("https://m.youtube.com/watch?v=$id"))
    @Test fun `short url`() = assertEquals(id, YoutubeLinks.parseVideoId("https://youtu.be/$id?si=abc"))
    @Test fun `shorts url`() = assertEquals(id, YoutubeLinks.parseVideoId("https://www.youtube.com/shorts/$id"))
    @Test fun `embed url`() = assertEquals(id, YoutubeLinks.parseVideoId("https://www.youtube.com/embed/$id"))
    @Test fun `music url`() = assertEquals(id, YoutubeLinks.parseVideoId("https://music.youtube.com/watch?v=$id"))

    @Test fun `channel url is not a video`() = assertNull(YoutubeLinks.parseVideoId("https://www.youtube.com/@YouTube"))
    @Test fun `other site`() = assertNull(YoutubeLinks.parseVideoId("https://example.com/watch?v=$id"))
    @Test fun `garbage`() = assertNull(YoutubeLinks.parseVideoId("not a video"))
    @Test fun `empty`() = assertNull(YoutubeLinks.parseVideoId(""))

    // Links opened with or shared to the app.
    @Test fun `shared text with a video link`() =
        assertEquals(LinkTarget.Video(id), YoutubeLinks.parseLink("Watch this! https://youtu.be/$id?si=abc."))

    @Test fun `watch url inside a playlist opens the video`() =
        assertEquals(LinkTarget.Video(id), YoutubeLinks.parseLink("https://www.youtube.com/watch?v=$id&list=PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"))

    @Test fun `playlist link`() {
        val target = YoutubeLinks.parseLink("https://www.youtube.com/playlist?list=PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG")
        assertTrue(target is LinkTarget.Playlist && "list=PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG" in target.url)
    }

    @Test fun `channel links`() {
        val byId = YoutubeLinks.parseLink("https://www.youtube.com/channel/UCK8sQmJBp8GCxrOtXWBpyEA")
        assertEquals(LinkTarget.Channel("https://www.youtube.com/channel/UCK8sQmJBp8GCxrOtXWBpyEA"), byId)
        assertTrue(YoutubeLinks.parseLink("https://m.youtube.com/@Google") is LinkTarget.Channel)
    }

    @Test fun `unsupported links`() {
        assertNull(YoutubeLinks.parseLink("https://www.youtube.com/feed/trending"))
        assertNull(YoutubeLinks.parseLink("https://example.com/watch?v=$id"))
        assertNull(YoutubeLinks.parseLink("no link here"))
    }
}
