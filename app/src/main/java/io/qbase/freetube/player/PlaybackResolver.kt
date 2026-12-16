package io.qbase.freetube.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.data.prefs.Settings
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.data.repository.VideoRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Turns a video id into a playable MediaItem: fresh stream URLs plus a [PlaybackPlan] as the item's tag. */
@Singleton
class PlaybackResolver @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val videoRepository: VideoRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend fun resolve(videoId: String, forceRefresh: Boolean = false): Outcome<MediaItem> {
        val detail = when (val result = videoRepository.getVideoDetail(videoId, forceRefresh)) {
            is Outcome.Success -> result.value
            is Outcome.Failure -> return result
        }
        val plan = planPlayback(detail, HardwareCodecs.families, targetHeight(settingsRepository.settings.first()))
            ?: return Outcome.Failure(AppError.Unavailable("No playable stream"))
        return Outcome.Success(mediaItem(detail, plan))
    }

    /** Default quality from settings: the Wi-Fi value on unmetered networks, the mobile value otherwise. */
    fun targetHeight(settings: Settings): Int {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val unmetered = cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        return if (unmetered) settings.defaultQualityWifi else settings.defaultQualityMobile
    }

    private fun mediaItem(detail: VideoDetail, plan: PlaybackPlan): MediaItem {
        val video = detail.summary
        return MediaItem.Builder()
            .setMediaId(video.id)
            // Placeholder URI: the real sources come from the plan, see FreeTubeMediaSourceFactory.
            .setUri("freetube://video/${video.id}")
            .setTag(plan)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(video.title)
                    .setArtist(video.channelName)
                    .setArtworkUri(video.thumbnailUrl?.toUri())
                    .setDurationMs(video.durationSec?.times(1000))
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build(),
            )
            .build()
    }
}

/** Whether [detail] has anything the player can play at all; the UI checks this before asking for playback. */
fun VideoDetail.isPlayable(): Boolean = planPlayback(this, emptySet(), targetHeight = 1080) != null
