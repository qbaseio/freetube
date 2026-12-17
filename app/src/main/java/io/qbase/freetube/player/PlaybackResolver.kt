package io.qbase.freetube.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.common.MediaItem
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.core.logging.appLog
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
            ?: return Outcome.Failure(AppError.Unavailable("No playable stream")).also {
                appLog.info("Resolved $videoId: no playable stream")
            }
        appLog.info("Resolved $videoId${if (forceRefresh) " (refreshed)" else ""}: ${plan.describe()}")
        return Outcome.Success(mediaItem(detail, plan))
    }

    /** Default quality from settings: the Wi-Fi value on unmetered networks, the mobile value otherwise. */
    fun targetHeight(settings: Settings): Int {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val unmetered = cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        return if (unmetered) settings.defaultQualityWifi else settings.defaultQualityMobile
    }

    private fun mediaItem(detail: VideoDetail, plan: PlaybackPlan): MediaItem =
        MediaItem.Builder()
            .setMediaId(detail.summary.id)
            // Placeholder URI: the real sources come from the plan, see FreeTubeMediaSourceFactory.
            .setUri(MediaItems.videoUri(detail.summary.id))
            .setTag(plan)
            .setMediaMetadata(MediaItems.metadata(detail.summary))
            .build()
}

/** Whether [detail] has anything the player can play at all; the UI checks this before asking for playback. */
fun VideoDetail.isPlayable(): Boolean = planPlayback(this, emptySet(), targetHeight = 1080) != null
