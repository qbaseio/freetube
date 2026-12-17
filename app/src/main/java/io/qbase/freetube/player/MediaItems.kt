package io.qbase.freetube.player

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.qbase.freetube.core.model.VideoSummary

/**
 * How videos travel between the UI, the session and the player. Controllers send items with only the video id
 * and metadata; the service gives each a placeholder [videoUri], and [ResolvingMediaSource] fetches the stream
 * URLs when the player prepares the item.
 */
object MediaItems {
    const val SCHEME = "freetube"

    private const val EXTRA_CHANNEL_URL = "freetube.channel_url"
    private const val EXTRA_DURATION_SEC = "freetube.duration_sec"
    private const val EXTRA_IS_LIVE = "freetube.is_live"

    /** Placeholder URI of a video that is not resolved yet. */
    fun videoUri(videoId: String) = "$SCHEME://video/$videoId".toUri()

    fun isPlaceholder(item: MediaItem): Boolean = item.localConfiguration?.uri?.scheme == SCHEME

    private const val FILE_ID_PREFIX = "file:"

    /** The media id of a downloaded file whose name holds no video id (DESIGN.md §6.8). */
    fun fileMediaId(documentId: String) = "$FILE_ID_PREFIX$documentId"

    /** Whether [mediaId] stands for a YouTube video; false for a file without a video id (no history, segments or related). */
    fun isVideoId(mediaId: String?): Boolean = !mediaId.isNullOrEmpty() && !mediaId.startsWith(FILE_ID_PREFIX)

    /** An item for a controller to send: id and metadata only. */
    fun of(video: VideoSummary): MediaItem =
        MediaItem.Builder().setMediaId(video.id).setMediaMetadata(metadata(video)).build()

    fun metadata(video: VideoSummary): MediaMetadata = MediaMetadata.Builder()
        .setTitle(video.title)
        .setArtist(video.channelName)
        .setArtworkUri(video.thumbnailUrl?.toUri())
        .setDurationMs(video.durationSec?.times(1000))
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setExtras(
            Bundle().apply {
                video.channelUrl?.let { putString(EXTRA_CHANNEL_URL, it) }
                video.durationSec?.let { putLong(EXTRA_DURATION_SEC, it) }
                putBoolean(EXTRA_IS_LIVE, video.isLive)
            },
        )
        .build()

    /** The video an item stands for, for history and the queue list. */
    fun toVideo(item: MediaItem): VideoSummary {
        val m = item.mediaMetadata
        val extras = m.extras
        return VideoSummary(
            id = item.mediaId,
            title = m.title?.toString().orEmpty(),
            channelName = m.artist?.toString().orEmpty(),
            channelUrl = extras?.getString(EXTRA_CHANNEL_URL),
            thumbnailUrl = m.artworkUri?.toString(),
            durationSec = extras?.takeIf { it.containsKey(EXTRA_DURATION_SEC) }?.getLong(EXTRA_DURATION_SEC)
                ?: m.durationMs?.div(1000),
            viewCount = null,
            uploadedText = null,
            uploadedAtEpochMs = null,
            isLive = extras?.getBoolean(EXTRA_IS_LIVE) == true,
        )
    }
}
