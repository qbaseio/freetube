package io.qbase.freetube.player

import io.qbase.freetube.core.model.VideoSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoplayTest {
    private fun video(id: String, live: Boolean = false, short: Boolean = false) =
        VideoSummary(id, id, "c", null, null, 60, null, null, null, isLive = live, isShort = short)

    @Test
    fun `skips live, shorts and queued videos`() {
        val related = listOf(video("live", live = true), video("short", short = true), video("queued"), video("next"), video("later"))
        assertEquals("next", pickAutoplayNext(related, setOf("queued", "current"))?.id)
    }

    @Test
    fun `nothing suitable`() {
        assertNull(pickAutoplayNext(listOf(video("current")), setOf("current")))
        assertNull(pickAutoplayNext(emptyList(), emptySet()))
    }
}
