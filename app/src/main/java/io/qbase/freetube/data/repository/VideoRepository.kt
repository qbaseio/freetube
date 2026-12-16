package io.qbase.freetube.data.repository

import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.data.extractor.YoutubeExtractor
import io.qbase.freetube.data.extractor.YoutubeLinks
import io.qbase.freetube.data.extractor.toAppError
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

@Singleton
class VideoRepository @Inject constructor(
    private val extractor: YoutubeExtractor,
) {
    private val cacheLock = Mutex()
    private val cache = object : LinkedHashMap<String, VideoDetail>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoDetail>) = size > CACHE_SIZE
    }

    /**
     * Resolves a video id or URL. Results are cached in memory until their stream URLs expire;
     * pass [forceRefresh] after a playback or download 403.
     */
    suspend fun getVideoDetail(idOrUrl: String, forceRefresh: Boolean = false): Outcome<VideoDetail> {
        val id = YoutubeLinks.parseVideoId(idOrUrl)
            ?: return Outcome.Failure(AppError.InvalidInput("Not a YouTube video id or URL"))

        if (!forceRefresh) {
            cacheLock.withLock { cache[id] }
                ?.takeIf { it.streams.expiresAtEpochMs > System.currentTimeMillis() }
                ?.let { return Outcome.Success(it) }
        }

        return try {
            val detail = extractor.getVideoDetail(id)
            cacheLock.withLock { cache[id] = detail }
            Outcome.Success(detail)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Outcome.Failure(e.toAppError())
        }
    }

    private companion object {
        const val CACHE_SIZE = 32
    }
}
