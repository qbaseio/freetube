package io.qbase.freetube.data.repository

import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.ChannelRef
import io.qbase.freetube.core.model.FeedRefreshResult
import io.qbase.freetube.core.model.Subscription
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.db.FeedDao
import io.qbase.freetube.data.db.FeedVideoEntity
import io.qbase.freetube.data.db.SubscriptionDao
import io.qbase.freetube.data.db.SubscriptionEntity
import io.qbase.freetube.data.db.VideoColumns
import io.qbase.freetube.data.extractor.toAppError
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/** Where the feed gets a channel's latest uploads; the extractor in the app, a fake in tests. */
fun interface ChannelUploadsSource {
    suspend fun latest(channelUrl: String): List<VideoSummary>
}

/**
 * Local subscriptions and the feed of their uploads (DESIGN.md §5.4). The feed is cached in Room and refreshed
 * when it is older than [FEED_MAX_AGE_MS] (Home asks on open) or when the user pulls to refresh.
 */
@Singleton
class SubscriptionRepository @Inject constructor(
    private val subscriptions: SubscriptionDao,
    private val feed: FeedDao,
    private val uploads: ChannelUploadsSource,
) {
    /** Replaced in tests. */
    internal var clock: () -> Long = System::currentTimeMillis

    private val refreshLock = Mutex()
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _lastRefresh = MutableStateFlow<FeedRefreshResult?>(null)
    val lastRefresh: StateFlow<FeedRefreshResult?> = _lastRefresh.asStateFlow()

    fun observeAll(): Flow<List<Subscription>> =
        subscriptions.observeAll().map { rows -> rows.map { Subscription(it.url, it.name, it.avatarUrl, it.subscribedAt) } }

    fun observeIsSubscribed(channelUrl: String): Flow<Boolean> = subscriptions.observeIsSubscribed(channelUrl)

    suspend fun hasSubscriptions(): Boolean = subscriptions.count() > 0

    fun observeFeed(): Flow<List<VideoSummary>> =
        feed.observeLatest(FEED_LIMIT).map { rows -> rows.map { it.video.toSummary() } }

    /** Subscribes (or refreshes the stored name and avatar), then fetches the channel's uploads. */
    suspend fun subscribe(channel: ChannelRef) {
        subscriptions.insert(SubscriptionEntity(channel.url, channel.name, channel.avatarUrl, subscribedAt = clock()))
        subscriptions.updateChannel(channel.url, channel.name, channel.avatarUrl)
        refreshChannel(channel.url, clock())
    }

    suspend fun unsubscribe(channelUrl: String) = subscriptions.unsubscribe(channelUrl)

    /**
     * Fetches the uploads of every channel that is due ([force]: all of them), a few at a time.
     * Returns null if another refresh was already running (it covers this one).
     */
    suspend fun refreshFeed(force: Boolean): FeedRefreshResult? {
        if (!refreshLock.tryLock()) return null
        try {
            _refreshing.value = true
            val now = clock()
            val due = dueForRefresh(subscriptions.all(), now, force)
            val limit = Semaphore(PARALLEL_FETCHES)
            val errors = coroutineScope {
                due.map { sub -> async { limit.withPermit { refreshChannel(sub.url, now) } } }.awaitAll()
            }.filterNotNull()
            return FeedRefreshResult(updated = due.size - errors.size, failed = errors.size, firstError = errors.firstOrNull())
                .also { _lastRefresh.value = it }
        } finally {
            _refreshing.value = false
            refreshLock.unlock()
        }
    }

    /** Returns the error, or null on success. */
    private suspend fun refreshChannel(url: String, now: Long): AppError? = try {
        val videos = uploads.latest(url)
        feed.replaceChannel(url, videos.map { FeedVideoEntity(it.id, url, VideoColumns.of(it), fetchedAt = now) })
        subscriptions.setRefreshedAt(url, now)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.toAppError()
    }

    companion object {
        const val FEED_MAX_AGE_MS = 30 * 60 * 1000L
        const val FEED_LIMIT = 500
        private const val PARALLEL_FETCHES = 4
    }
}

/** Subscriptions whose uploads should be fetched now: never fetched, older than the max age, or all if [force]. */
internal fun dueForRefresh(
    all: List<SubscriptionEntity>,
    now: Long,
    force: Boolean,
    maxAgeMs: Long = SubscriptionRepository.FEED_MAX_AGE_MS,
): List<SubscriptionEntity> =
    if (force) all else all.filter { it.refreshedAt == null || now - it.refreshedAt >= maxAgeMs }
