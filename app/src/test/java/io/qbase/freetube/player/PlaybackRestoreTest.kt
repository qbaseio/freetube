package io.qbase.freetube.player

import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.repository.SavedItem
import io.qbase.freetube.data.repository.SavedSession
import io.qbase.freetube.data.repository.SavedState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackRestoreTest {
    private fun item(id: String, durationSec: Long? = 600, isLive: Boolean = false) = SavedItem(
        VideoSummary(
            id = id, title = id, channelName = "c", channelUrl = null, thumbnailUrl = null, durationSec = durationSec,
            viewCount = null, uploadedText = null, uploadedAtEpochMs = null, isLive = isLive,
        ),
    )

    private fun session(vararg ids: String, index: Int, positionMs: Long = 60_000) =
        SavedSession(ids.map { item(it) }, SavedState(index, positionMs))

    private fun restore(session: SavedSession, dropped: Set<String> = emptySet()) =
        planRestore(session) { saved -> saved.video.id.takeIf { it !in dropped } }

    @Test
    fun `continues the current item where it stopped`() {
        assertEquals(RestorePlan(listOf("a", "b", "c"), 1, 60_000), restore(session("a", "b", "c", index = 1)))
    }

    @Test
    fun `items dropped before the current one move it up, after it don't`() {
        assertEquals(RestorePlan(listOf("b", "c"), 0, 60_000), restore(session("a", "b", "c", index = 1), setOf("a")))
        assertEquals(RestorePlan(listOf("a", "b"), 1, 60_000), restore(session("a", "b", "c", index = 1), setOf("c")))
    }

    @Test
    fun `a dropped current item gives way to the next one, from its start`() {
        assertEquals(RestorePlan(listOf("a", "c"), 1, 0), restore(session("a", "b", "c", index = 1), setOf("b")))
        assertEquals(RestorePlan(listOf("a", "b"), 1, 0), restore(session("a", "b", "c", index = 2), setOf("c")))
    }

    @Test
    fun `nothing to restore`() {
        assertNull(restore(session("a", "b", index = 0), setOf("a", "b")))
        assertNull(restore(SavedSession(emptyList(), SavedState(0, 0))))
    }

    @Test
    fun `a nearly finished video starts over`() {
        assertEquals(0L, restore(session("a", index = 0, positionMs = 595_000))?.positionMs)
    }

    @Test
    fun `a live stream has no position, an unknown duration keeps it`() {
        val live = SavedSession(listOf(item("a", durationSec = null, isLive = true)), SavedState(0, 60_000))
        assertEquals(0L, restore(live)?.positionMs)
        val unknown = SavedSession(listOf(item("a", durationSec = null)), SavedState(0, 60_000))
        assertEquals(60_000L, restore(unknown)?.positionMs)
    }

    @Test
    fun `an index outside the queue is brought back into it`() {
        assertEquals(1, restore(session("a", "b", index = 7))?.index)
    }
}
