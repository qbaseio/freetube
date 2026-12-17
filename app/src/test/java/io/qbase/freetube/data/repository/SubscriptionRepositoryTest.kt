package io.qbase.freetube.data.repository

import io.qbase.freetube.core.model.ChannelRef
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.db.FeedDao
import io.qbase.freetube.data.db.FeedVideoEntity
import io.qbase.freetube.data.db.SubscriptionDao
import io.qbase.freetube.data.db.SubscriptionEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SubscriptionRepositoryTest {

    private val subs = FakeSubscriptionDao()
    private val feed = FakeFeedDao(subs)
    private val fetched = mutableListOf<String>()
    private var uploads: suspend (String) -> List<VideoSummary> = { url -> listOf(video("$url-1", url), video("$url-2", url)) }
    private val repo = SubscriptionRepository(subs, feed) { url ->
        fetched += url
        uploads(url)
    }.also { it.clock = { now } }
    private var now = 1_000_000_000L

    @Test
    fun `subscribing fetches that channel's uploads into the feed`() = runTest {
        repo.subscribe(ChannelRef("A", "Channel A", null))

        assertEquals(listOf("A"), fetched)
        assertEquals(setOf("A-1", "A-2"), repo.observeFeed().first().map { it.id }.toSet())
        assertTrue(repo.observeIsSubscribed("A").first())
    }

    @Test
    fun `refresh fetches only stale channels unless forced`() = runTest {
        repo.subscribe(ChannelRef("A", "A", null))
        repo.subscribe(ChannelRef("B", "B", null))
        fetched.clear()

        now += 60_000
        assertEquals(0, repo.refreshFeed(force = false)!!.updated)
        assertEquals(emptyList<String>(), fetched)

        now += SubscriptionRepository.FEED_MAX_AGE_MS
        assertEquals(2, repo.refreshFeed(force = false)!!.updated)
        assertEquals(setOf("A", "B"), fetched.toSet())

        fetched.clear()
        assertEquals(2, repo.refreshFeed(force = true)!!.updated)
        assertEquals(2, fetched.size)
    }

    @Test
    fun `a failing channel is counted and keeps its cached videos`() = runTest {
        repo.subscribe(ChannelRef("A", "A", null))
        repo.subscribe(ChannelRef("B", "B", null))
        uploads = { url -> if (url == "B") throw IOException("offline") else listOf(video("A-3", url)) }

        val result = repo.refreshFeed(force = true)!!

        assertEquals(1, result.updated)
        assertEquals(1, result.failed)
        // A was replaced by its latest fetch; B's earlier videos stay.
        assertEquals(setOf("A-3", "B-1", "B-2"), repo.observeFeed().first().map { it.id }.toSet())
        assertEquals(result, repo.lastRefresh.value)
    }

    @Test
    fun `unsubscribing removes the channel's videos from the feed`() = runTest {
        repo.subscribe(ChannelRef("A", "A", null))
        repo.subscribe(ChannelRef("B", "B", null))

        repo.unsubscribe("A")

        assertEquals(setOf("B-1", "B-2"), repo.observeFeed().first().map { it.id }.toSet())
    }

    @Test
    fun `a refresh while another runs returns null`() = runTest {
        repo.subscribe(ChannelRef("A", "A", null))
        val gate = CompletableDeferred<Unit>()
        uploads = { gate.await(); emptyList() }

        val first = async { repo.refreshFeed(force = true) }
        runCurrent()
        assertTrue(repo.refreshing.value)
        assertNull(repo.refreshFeed(force = true))

        gate.complete(Unit)
        assertEquals(1, first.await()!!.updated)
        assertEquals(false, repo.refreshing.value)
    }

    private fun video(id: String, channel: String) = VideoSummary(
        id = id, title = id, channelName = channel, channelUrl = channel, thumbnailUrl = null, durationSec = null,
        viewCount = null, uploadedText = null, uploadedAtEpochMs = id.last().code.toLong(), isLive = false,
    )
}

private class FakeSubscriptionDao : SubscriptionDao {
    val rows = MutableStateFlow<Map<String, SubscriptionEntity>>(emptyMap())
    val feedRows = MutableStateFlow<Map<String, FeedVideoEntity>>(emptyMap())

    override fun observeAll(): Flow<List<SubscriptionEntity>> = rows.map { it.values.sortedBy(SubscriptionEntity::name) }
    override suspend fun all() = rows.value.values.toList()
    override fun observeIsSubscribed(url: String) = rows.map { url in it }
    override suspend fun count() = rows.value.size
    override suspend fun insert(subscription: SubscriptionEntity) {
        if (subscription.url !in rows.value) rows.value += subscription.url to subscription
    }
    override suspend fun updateChannel(url: String, name: String, avatarUrl: String?) {
        rows.value[url]?.let { rows.value += url to it.copy(name = name, avatarUrl = avatarUrl) }
    }
    override suspend fun setRefreshedAt(url: String, at: Long) {
        rows.value[url]?.let { rows.value += url to it.copy(refreshedAt = at) }
    }
    override suspend fun delete(url: String) { rows.value -= url }
    override suspend fun deleteFeed(url: String) { feedRows.value = feedRows.value.filterValues { it.subscriptionUrl != url } }
}

private class FakeFeedDao(private val subs: FakeSubscriptionDao) : FeedDao {
    override fun observeLatest(limit: Int): Flow<List<FeedVideoEntity>> = subs.feedRows.map { rows ->
        rows.values.filter { it.subscriptionUrl in subs.rows.value }
            .sortedByDescending { it.video.uploadedAt }
            .take(limit)
    }
    override suspend fun upsert(videos: List<FeedVideoEntity>) { subs.feedRows.value += videos.associateBy { it.id } }
    override suspend fun deleteOthers(url: String, keep: List<String>) {
        subs.feedRows.value = subs.feedRows.value.filterValues { it.subscriptionUrl != url || it.id in keep }
    }
}
