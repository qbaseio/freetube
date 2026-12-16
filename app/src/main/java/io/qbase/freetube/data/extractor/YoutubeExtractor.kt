package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.core.util.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Entry point to NewPipeExtractor. Extractor calls block, so every call switches to [io].
 * Methods throw; callers map exceptions with [toAppError].
 */
@Singleton
class YoutubeExtractor @Inject constructor(
    private val downloader: Downloader,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    /** Must run once, before any other call. [io.qbase.freetube.FreeTubeApp] calls it at startup. */
    fun init(locale: Locale = Locale.getDefault()) {
        val country = locale.country.takeIf { it.length == 2 }?.let(::ContentCountry) ?: ContentCountry.DEFAULT
        NewPipe.init(downloader, Localization.fromLocale(locale), country)
    }

    suspend fun getVideoDetail(videoId: String): VideoDetail = withContext(io) {
        StreamInfo.getInfo(ServiceList.YouTube, YoutubeLinks.watchUrl(videoId))
            .toVideoDetail(nowEpochMs = System.currentTimeMillis())
    }
}
