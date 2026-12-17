package io.qbase.freetube.data.repository

import io.qbase.freetube.core.model.HistoryEntry
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.db.HistoryDao
import io.qbase.freetube.data.db.HistoryEntity
import io.qbase.freetube.data.db.VideoColumns
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Watch history with the last position of each video. [io.qbase.freetube.player.PlaybackService] records it. */
@Singleton
class HistoryRepository @Inject constructor(
    private val dao: HistoryDao,
) {
    private var writes = 0

    fun observeRecent(limit: Int = MAX_ENTRIES): Flow<List<HistoryEntry>> =
        dao.observeRecent(limit).map { rows -> rows.map { HistoryEntry(it.video.toSummary(), it.positionMs, it.watchedAt) } }

    suspend fun record(video: VideoSummary, positionMs: Long, at: Long = System.currentTimeMillis()) {
        dao.upsert(HistoryEntity(video.id, VideoColumns.of(video), positionMs.coerceAtLeast(0), at))
        if (++writes % TRIM_EVERY == 0) dao.trim(MAX_ENTRIES)
    }

    /** Where to start [video] so it continues where the user stopped, or null to start from the beginning. */
    suspend fun resumePositionMs(video: VideoSummary): Long? =
        if (video.isLive) null else resumePositionMs(dao.position(video.id), video.durationSec)

    suspend fun remove(videoId: String) = dao.delete(videoId)

    suspend fun clear() = dao.clear()

    companion object {
        const val MAX_ENTRIES = 1000
        private const val TRIM_EVERY = 50
    }
}

/**
 * Resume rule: continue from [savedMs] unless the user barely started (under 5 s) or had nearly finished
 * (the last 10 s, or 95 %), in which case playback starts over.
 */
internal fun resumePositionMs(savedMs: Long?, durationSec: Long?): Long? {
    if (savedMs == null || savedMs < MIN_RESUME_MS) return null
    val durationMs = durationSec?.takeIf { it > 0 }?.times(1000) ?: return savedMs
    if (savedMs >= durationMs - END_MARGIN_MS || savedMs >= durationMs * 0.95) return null
    return savedMs
}

private const val MIN_RESUME_MS = 5_000L
private const val END_MARGIN_MS = 10_000L
