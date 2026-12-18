package io.qbase.freetube.player

import io.qbase.freetube.core.model.ChannelSummary
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.VideoSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueSourceTest {
    private fun video(id: String, live: Boolean = false, short: Boolean = false) =
        ListItem.Video(VideoSummary(id, id, "c", null, null, 60, null, null, null, isLive = live, isShort = short), "u/$id")

    @Test
    fun `appends the page in order without queued videos`() {
        val page = listOf(video("a"), video("queued"), video("b"), video("a"))
        assertEquals(listOf("a", "b"), pickPlaylistAppend(page, setOf("queued")).map { it.id })
    }

    @Test
    fun `keeps live streams and shorts that belong to the playlist, skips non-videos`() {
        val channel = ListItem.Channel(ChannelSummary("c", "C", null, null, null, null, false))
        val page = listOf(video("live", live = true), channel, video("short", short = true))
        assertEquals(listOf("live", "short"), pickPlaylistAppend(page, emptySet()).map { it.id })
    }

    @Test
    fun `position uses the playlist count, or the queue when it is larger or unknown`() {
        assertEquals("4/123", playlistPosition(3, 100, 123))
        assertEquals("1/5", playlistPosition(0, 5, null))
        assertEquals("7/8", playlistPosition(6, 8, 3))
    }

    @Test
    fun `continuation starts near the end of the queue`() {
        assertFalse(needsPlaylistContinuation(0, 100))
        assertFalse(needsPlaylistContinuation(96, 100))
        assertTrue(needsPlaylistContinuation(97, 100))
        assertTrue(needsPlaylistContinuation(99, 100))
        assertFalse(needsPlaylistContinuation(-1, 0))
    }
}
