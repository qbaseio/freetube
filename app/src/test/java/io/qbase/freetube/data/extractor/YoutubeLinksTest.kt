package io.qbase.freetube.data.extractor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
