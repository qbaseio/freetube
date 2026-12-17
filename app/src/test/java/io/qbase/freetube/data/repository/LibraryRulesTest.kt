package io.qbase.freetube.data.repository

import io.qbase.freetube.data.db.SubscriptionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryRulesTest {

    private fun sub(url: String, refreshedAt: Long?) = SubscriptionEntity(url, url, null, subscribedAt = 0, refreshedAt = refreshedAt)

    @Test
    fun `refresh picks channels never fetched or older than the max age`() {
        val now = 10_000_000L
        val all = listOf(
            sub("never", null),
            sub("fresh", now - 60_000),
            sub("stale", now - SubscriptionRepository.FEED_MAX_AGE_MS),
        )
        assertEquals(listOf("never", "stale"), dueForRefresh(all, now, force = false).map { it.url })
        assertEquals(listOf("never", "fresh", "stale"), dueForRefresh(all, now, force = true).map { it.url })
    }

    @Test
    fun `resume continues from the saved position`() {
        assertEquals(120_000L, resumePositionMs(120_000, durationSec = 600))
        // Unknown duration (live replays, some feeds): trust the position.
        assertEquals(120_000L, resumePositionMs(120_000, durationSec = null))
    }

    @Test
    fun `resume starts over when barely started or nearly finished`() {
        assertNull(resumePositionMs(null, 600))
        assertNull(resumePositionMs(4_000, 600))
        assertNull(resumePositionMs(592_000, 600)) // last 10 s
        assertNull(resumePositionMs(600_000, 600)) // finished
        assertNull(resumePositionMs(5_000_000, 5_200)) // 96 % of a long video
    }
}
