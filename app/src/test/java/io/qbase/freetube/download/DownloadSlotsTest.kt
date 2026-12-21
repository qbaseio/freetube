package io.qbase.freetube.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadSlotsTest {
    @Test
    fun `free slots go to the lowest waiting ids`() {
        assertEquals(setOf(2L, 3L), nextToRun(SlotState(waiting = setOf(5, 3, 2, 9)), max = 2))
        assertEquals(setOf(3L), nextToRun(SlotState(waiting = setOf(5, 3, 9), active = 1), max = 2))
    }

    @Test
    fun `nothing starts while every slot is busy`() {
        assertEquals(emptySet<Long>(), nextToRun(SlotState(waiting = setOf(1, 2), active = 2), max = 2))
        assertEquals(emptySet<Long>(), nextToRun(SlotState(waiting = setOf(1), active = 3), max = 2))
    }

    @Test
    fun `a cap below one still runs one at a time`() {
        assertEquals(setOf(4L), nextToRun(SlotState(waiting = setOf(7, 4)), max = 0))
    }
}
