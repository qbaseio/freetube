package io.qbase.freetube.core.model

/** A video as shown in lists (search results, related videos, feeds). */
data class VideoSummary(
    val id: String,
    val title: String,
    val channelName: String,
    val channelUrl: String?,
    val thumbnailUrl: String?,
    val durationSec: Long?,
    val viewCount: Long?,
    /** Relative text from YouTube such as "2 days ago"; null when only [uploadedAtEpochMs] is known. */
    val uploadedText: String?,
    val uploadedAtEpochMs: Long?,
    val isLive: Boolean,
    val isShort: Boolean = false,
)

/** Everything needed by the video detail screen, the player and the downloader. */
data class VideoDetail(
    val summary: VideoSummary,
    val description: RichText,
    val likeCount: Long?,
    val channelAvatarUrl: String?,
    val streams: StreamSet,
    val related: List<VideoSummary>,
    val chapters: List<Chapter>,
)

data class RichText(val content: String, val format: Format) {
    enum class Format { HTML, MARKDOWN, PLAIN_TEXT }
}

data class Chapter(val title: String, val startSec: Int)

/**
 * Playable and downloadable streams of one video.
 *
 * Stream URLs expire; never persist them and re-resolve after [expiresAtEpochMs] or on HTTP 403.
 */
data class StreamSet(
    /** DASH adaptive video without audio: all qualities above ~360p live here. */
    val videoOnly: List<VideoStream>,
    /** DASH adaptive audio. */
    val audioOnly: List<AudioStream>,
    /** Progressive streams with audio and video (usually only 360p). */
    val muxed: List<VideoStream>,
    val dashManifestUrl: String?,
    val hlsUrl: String?,
    val expiresAtEpochMs: Long,
)

enum class Container(val extension: String) {
    MP4("mp4"), WEBM("webm"), M4A("m4a"), WEBM_AUDIO("webm"), OPUS("opus"), THREE_GP("3gp"), OTHER("bin")
}

data class VideoStream(
    val url: String,
    val itag: Int,
    val container: Container,
    val codec: String?,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrate: Int,
    val contentLength: Long?,
    val initRange: LongRange?,
    val indexRange: LongRange?,
)

data class AudioStream(
    val url: String,
    val itag: Int,
    val container: Container,
    val codec: String?,
    val bitrate: Int,
    val sampleRate: Int?,
    val language: String?,
    /** False for dubbed, descriptive and secondary tracks; true for the original (or the only) track. */
    val isOriginalTrack: Boolean,
    val contentLength: Long?,
    val initRange: LongRange?,
    val indexRange: LongRange?,
)
