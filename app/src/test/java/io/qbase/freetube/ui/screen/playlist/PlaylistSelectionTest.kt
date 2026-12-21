package io.qbase.freetube.ui.screen.playlist

import io.qbase.freetube.core.model.VideoSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistSelectionTest {
    private val order = (1..8).map { "v$it" }

    @Test
    fun `a long-press starts selecting, a second one selects the range between`() {
        val first = PlaylistSelection().longPress(order, "v2")
        assertEquals(setOf("v2"), first.ids)
        val range = first.longPress(order, "v5")
        assertEquals(setOf("v2", "v3", "v4", "v5"), range.ids)
        // Upwards from the new anchor, keeping what was selected.
        assertEquals(setOf("v1", "v2", "v3", "v4", "v5"), range.longPress(order, "v1").ids)
    }

    @Test
    fun `taps toggle, and removing the last one ends the selection`() {
        val s = PlaylistSelection().longPress(order, "v3").toggle("v6")
        assertEquals(setOf("v3", "v6"), s.ids)
        val none = s.toggle("v3").toggle("v6")
        assertFalse(none.active)
        assertEquals(null, none.anchor)
    }

    @Test
    fun `an anchor no longer loaded starts a new range there`() {
        val s = PlaylistSelection(setOf("gone"), anchor = "gone").longPress(order, "v4")
        assertEquals(setOf("gone", "v4"), s.ids)
        assertEquals("v4", s.anchor)
    }

    @Test
    fun `the batch is in playlist order, not tap order`() {
        val videos = order.map { VideoSummary(id = it, title = it, channelName = "c", channelUrl = null, thumbnailUrl = null, durationSec = null, viewCount = null, uploadedText = null, uploadedAtEpochMs = null, isLive = false) }
        val s = PlaylistSelection().longPress(order, "v7").toggle("v2").toggle("v5")
        assertEquals(listOf("v2", "v5", "v7"), s.inOrder(videos).map { it.id })
        assertTrue(s.active)
    }
}
