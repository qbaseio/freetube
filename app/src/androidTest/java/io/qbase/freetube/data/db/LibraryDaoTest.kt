package io.qbase.freetube.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The library queries on a real (in-memory) SQLite database. */
@RunWith(AndroidJUnit4::class)
class LibraryDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        AppDatabase::class.java,
    ).build()

    @After
    fun tearDown() = db.close()

    private fun video(id: String, uploadedAt: Long? = null, thumb: String? = "t-$id") = VideoColumns(
        videoId = id, title = id, channelName = "c", channelUrl = "C", thumbnailUrl = thumb, durationSec = 60,
        viewCount = null, uploadedAt = uploadedAt, isLive = false, isShort = false,
    )

    @Test
    fun feedShowsOnlySubscribedChannelsNewestFirst() = runTest {
        val subs = db.subscriptionDao()
        val feed = db.feedDao()
        subs.insert(SubscriptionEntity("A", "A", null, 0))
        subs.insert(SubscriptionEntity("B", "B", null, 0))
        feed.replaceChannel("A", listOf(FeedVideoEntity("a1", "A", video("a1", 10), 0), FeedVideoEntity("a2", "A", video("a2", 30), 0)))
        feed.replaceChannel("B", listOf(FeedVideoEntity("b1", "B", video("b1", 20), 0)))
        // Rows left behind by a refresh that finished after an unsubscribe must not show.
        feed.upsert(listOf(FeedVideoEntity("x1", "X", video("x1", 40), 0)))

        assertEquals(listOf("a2", "b1", "a1"), feed.observeLatest(10).first().map { it.id })

        feed.replaceChannel("A", listOf(FeedVideoEntity("a3", "A", video("a3", 50), 0)))
        assertEquals(listOf("a3", "b1"), feed.observeLatest(10).first().map { it.id })

        subs.unsubscribe("B")
        assertEquals(listOf("a3"), feed.observeLatest(10).first().map { it.id })
        assertEquals(false, subs.observeIsSubscribed("B").first())
    }

    @Test
    fun playlistKeepsOrderIgnoresDuplicatesAndDeletesItems() = runTest {
        val dao = db.localPlaylistDao()
        val id = dao.insert(LocalPlaylistEntity(name = "Mix", createdAt = 0, updatedAt = 0))
        dao.append(id, video("v1", thumb = "first"), at = 1)
        dao.append(id, video("v2"), at = 2)
        dao.append(id, video("v1"), at = 3) // already there
        dao.append(id, video("v3"), at = 4)
        dao.remove(id, "v2", at = 5)

        assertEquals(listOf("v1", "v3"), dao.observeItems(id).first().map { it.video.videoId })
        val row = dao.observeAll().first().single()
        assertEquals(2, row.videoCount)
        assertEquals("first", row.thumbnailUrl)
        assertEquals(listOf(id), dao.observeContaining("v3").first())

        dao.delete(id)
        assertTrue(dao.observeAll().first().isEmpty())
        assertTrue(dao.observeItems(id).first().isEmpty())
        assertNull(dao.observe(id).first())
    }

    @Test
    fun historyKeepsNewestEntries() = runTest {
        val dao = db.historyDao()
        (1..5).forEach { dao.upsert(HistoryEntity("v$it", video("v$it"), positionMs = it * 1000L, watchedAt = it.toLong())) }
        dao.upsert(HistoryEntity("v1", video("v1"), positionMs = 42_000, watchedAt = 10)) // watched again

        dao.trim(keep = 3)

        assertEquals(listOf("v1", "v5", "v4"), dao.observeRecent(10).first().map { it.id })
        assertEquals(42_000L, dao.position("v1"))
        assertNull(dao.position("v2"))
    }
}
