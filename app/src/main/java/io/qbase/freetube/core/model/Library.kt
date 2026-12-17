package io.qbase.freetube.core.model

/** A channel the user follows locally (no account). [url] is the canonical `/channel/UC…` URL. */
data class Subscription(
    val url: String,
    val name: String,
    val avatarUrl: String?,
    val subscribedAt: Long,
)

/** The channel fields needed to subscribe, from a channel page or a video page. */
data class ChannelRef(val url: String, val name: String, val avatarUrl: String?)

/** A watched video and where the user stopped. */
data class HistoryEntry(
    val video: VideoSummary,
    val positionMs: Long,
    val watchedAt: Long,
) {
    /** How far the user got, 0..1, or null when the duration is unknown. */
    val progress: Float?
        get() = video.durationSec?.takeIf { it > 0 }?.let { (positionMs / (it * 1000f)).coerceIn(0f, 1f) }
}

/** A playlist kept on the device. */
data class LocalPlaylist(
    val id: Long,
    val name: String,
    val videoCount: Int,
    val thumbnailUrl: String?,
)

/** Result of refreshing the subscriptions feed. */
data class FeedRefreshResult(val updated: Int, val failed: Int, val firstError: AppError?)
