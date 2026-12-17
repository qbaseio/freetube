package io.qbase.freetube.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForbiddenRetriesTest {

    @Test
    fun `refreshes again after the item played in between`() {
        val retries = ForbiddenRetries()
        repeat(5) {
            assertTrue(retries.onForbidden("a"))
            retries.onPlaying("a")
        }
    }

    @Test
    fun `gives up after refreshes that never get playback going`() {
        val retries = ForbiddenRetries()
        repeat(ForbiddenRetries.MAX_IN_A_ROW) { assertTrue(retries.onForbidden("a")) }
        assertFalse(retries.onForbidden("a"))
    }

    @Test
    fun `giving up lets a retry start over`() {
        val retries = ForbiddenRetries()
        repeat(ForbiddenRetries.MAX_IN_A_ROW) { retries.onForbidden("a") }
        assertFalse(retries.onForbidden("a"))
        assertTrue(retries.onForbidden("a"))
    }

    @Test
    fun `items are counted separately`() {
        val retries = ForbiddenRetries()
        repeat(ForbiddenRetries.MAX_IN_A_ROW) { retries.onForbidden("a") }
        assertTrue(retries.onForbidden("b"))
        retries.clear()
        assertTrue(retries.onForbidden("a"))
    }
}
