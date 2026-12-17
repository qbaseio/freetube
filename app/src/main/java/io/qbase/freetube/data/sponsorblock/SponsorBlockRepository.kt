package io.qbase.freetube.data.sponsorblock

import io.qbase.freetube.core.model.SegmentCategory
import io.qbase.freetube.core.model.SkipSegment
import io.qbase.freetube.core.util.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches SponsorBlock segments with the hashed-prefix API, so the video id is never sent (DESIGN.md §14.1).
 * Any failure or a timeout means no segments: playback never waits on SponsorBlock.
 */
@Singleton
class SponsorBlockRepository @Inject constructor(
    private val client: OkHttpClient,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    private val lock = Mutex()
    private val cache = HashMap<String, List<SkipSegment>>()

    suspend fun segments(server: String, videoId: String, categories: Set<SegmentCategory>): List<SkipSegment> {
        if (categories.isEmpty()) return emptyList()
        val key = "$server|$videoId|${categories.sorted()}"
        lock.withLock { cache[key] }?.let { return it }
        val result = withTimeoutOrNull(TIMEOUT_MS) { fetch(server, videoId, categories) } ?: return emptyList()
        lock.withLock { cache[key] = result }
        return result
    }

    private suspend fun fetch(server: String, videoId: String, categories: Set<SegmentCategory>): List<SkipSegment> =
        withContext(io) {
            try {
                val request = Request.Builder().url(SponsorBlockApi.url(server, videoId, categories)).build()
                val call = client.newCall(request)
                // Cancel the blocking call when the coroutine is cancelled (the timeout), not after the read timeout.
                val job = coroutineContext[kotlinx.coroutines.Job]
                val handle = job?.invokeOnCompletion { if (it != null) call.cancel() }
                try {
                    call.execute().use { response ->
                        // 404: no video with this prefix has segments.
                        if (!response.isSuccessful) emptyList() else SponsorBlockApi.parse(response.body.string(), videoId)
                    }
                } finally {
                    handle?.dispose()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }

    private companion object {
        const val TIMEOUT_MS = 2_000L
    }
}
