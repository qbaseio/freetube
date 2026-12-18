package io.qbase.freetube.ui.player

import io.qbase.freetube.core.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerGesturesTest {

    @Test
    fun `seek stays inside the video`() {
        assertEquals(15_000L, seekTarget(5_000, 60_000, 10_000))
        assertEquals(0L, seekTarget(4_000, 60_000, -10_000))
        assertEquals(60_000L, seekTarget(55_000, 60_000, 10_000))
    }

    @Test
    fun `seek forward is not clamped when the duration is unknown`() {
        assertEquals(15_000L, seekTarget(5_000, 0, 10_000))
        assertEquals(0L, seekTarget(5_000, -1, -10_000))
    }

    @Test
    fun `chapter is the last one started`() {
        val chapters = listOf(Chapter("Intro", 0), Chapter("Middle", 60), Chapter("End", 120))
        assertEquals("Intro", chapterAt(chapters, 59_999)?.title)
        assertEquals("Middle", chapterAt(chapters, 60_000)?.title)
        assertEquals("End", chapterAt(chapters, 500_000)?.title)
    }

    @Test
    fun `no chapter before the first one or without chapters`() {
        assertNull(chapterAt(listOf(Chapter("Late", 30)), 10_000))
        assertNull(chapterAt(emptyList(), 10_000))
    }

    @Test
    fun `speeds are formatted without trailing zeros`() {
        assertEquals("1×", formatSpeed(1f))
        assertEquals("2×", formatSpeed(2f))
        assertEquals("0.5×", formatSpeed(0.5f))
        assertEquals("1.25×", formatSpeed(1.25f))
        assertEquals("0.25×", formatSpeed(0.25f))
    }
}
