package io.qbase.freetube.player

import io.qbase.freetube.core.model.AudioStream
import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.core.model.Container
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.core.model.VideoStream

/** How the player should load a video. Built by [planPlayback]; turned into a MediaSource by [FreeTubeMediaSourceFactory]. */
sealed interface PlaybackPlan {
    /** Adaptive DASH built from the separate video-only and audio-only streams (DESIGN.md §7.3). */
    data class Dash(
        val video: List<VideoStream>,
        val audio: AudioStream,
        val durationSec: Long,
        val captions: List<CaptionTrack> = emptyList(),
    ) : PlaybackPlan

    /** Audio only, e.g. when no usable video stream exists. */
    data class AudioOnly(
        val audio: AudioStream,
        val durationSec: Long,
        val captions: List<CaptionTrack> = emptyList(),
    ) : PlaybackPlan

    /** A single progressive file with audio and video (usually ≤ 360p). */
    data class Progressive(val url: String, val captions: List<CaptionTrack> = emptyList()) : PlaybackPlan

    data class Hls(val url: String) : PlaybackPlan

    data class DashUrl(val url: String) : PlaybackPlan
}

enum class VideoCodecFamily { H264, VP9, AV1 }

fun codecFamily(codec: String?): VideoCodecFamily? {
    val c = codec?.lowercase() ?: return null
    return when {
        c.startsWith("avc1") || c.startsWith("avc3") -> VideoCodecFamily.H264
        c.startsWith("vp9") || c.startsWith("vp09") -> VideoCodecFamily.VP9
        c.startsWith("av01") -> VideoCodecFamily.AV1
        else -> null
    }
}

/**
 * Chooses how to play [detail].
 *
 * DASH needs each stream's init and index byte ranges. Only one codec family goes into the manifest,
 * so ExoPlayer's quality switching stays within one decoder. [hardwareFamilies] are the families this
 * device decodes in hardware; H.264 is always treated as playable. [targetHeight] is the quality the
 * user wants by default (DESIGN.md §10).
 */
fun planPlayback(
    detail: VideoDetail,
    hardwareFamilies: Set<VideoCodecFamily>,
    targetHeight: Int,
): PlaybackPlan? {
    val streams = detail.streams
    val durationSec = detail.summary.durationSec
    val captions = streams.captions

    if (detail.summary.isLive) {
        streams.hlsUrl?.let { return PlaybackPlan.Hls(it) }
        streams.dashManifestUrl?.let { return PlaybackPlan.DashUrl(it) }
    }

    val audio = selectAudio(streams.audioOnly)
    if (audio != null && durationSec != null) {
        val video = selectVideoFamily(streams.videoOnly, hardwareFamilies, targetHeight)
        if (video.isNotEmpty()) return PlaybackPlan.Dash(video, audio, durationSec, captions)
    }

    streams.muxed.maxByOrNull { it.height }?.let { return PlaybackPlan.Progressive(it.url, captions) }
    streams.hlsUrl?.let { return PlaybackPlan.Hls(it) }
    streams.dashManifestUrl?.let { return PlaybackPlan.DashUrl(it) }
    if (audio != null && durationSec != null) return PlaybackPlan.AudioOnly(audio, durationSec, captions)
    return null
}

/** Highest-bitrate original-language audio usable in DASH; M4A wins ties for wider decoder support. */
internal fun selectAudio(audio: List<AudioStream>): AudioStream? {
    val usable = audio.filter { it.isDashable() }
    val preferred = usable.filter { it.isOriginalTrack }.ifEmpty { usable }
    return preferred.maxWithOrNull(compareBy<AudioStream> { it.bitrate }.thenBy { it.container == Container.M4A })
}

/**
 * All usable streams of the chosen codec family, highest quality first.
 *
 * The family is the first of H.264, VP9, AV1 (most to least compatible) that this device plays in hardware
 * and that reaches the wanted height (capped at the best height available on any playable family).
 */
internal fun selectVideoFamily(
    video: List<VideoStream>,
    hardwareFamilies: Set<VideoCodecFamily>,
    targetHeight: Int,
): List<VideoStream> {
    val byFamily = video.filter { it.isDashable() }.groupBy { codecFamily(it.codec) }
        .filterKeys { it != null }
        .mapKeys { it.key!! }
    if (byFamily.isEmpty()) return emptyList()

    val playable = byFamily.filterKeys { it == VideoCodecFamily.H264 || it in hardwareFamilies }.ifEmpty { byFamily }
    val maxHeight = playable.mapValues { (_, streams) -> streams.maxOf { it.height } }
    val wanted = minOf(targetHeight, maxHeight.values.max())
    val family = VideoCodecFamily.entries.firstOrNull { (maxHeight[it] ?: 0) >= wanted }
        ?: maxHeight.maxBy { it.value }.key

    return playable.getValue(family)
        .sortedWith(compareByDescending<VideoStream> { it.height }.thenByDescending { it.fps }.thenByDescending { it.bitrate })
}

private fun VideoStream.isDashable() =
    initRange != null && indexRange != null && (container == Container.MP4 || container == Container.WEBM)

private fun AudioStream.isDashable() =
    initRange != null && indexRange != null && (container == Container.M4A || container == Container.WEBM_AUDIO)

/** A one-line summary of [this] plan for the log, without stream URLs (DESIGN.md §15.2). */
fun PlaybackPlan.describe(): String = when (this) {
    is PlaybackPlan.Dash -> {
        val family = video.firstNotNullOfOrNull { codecFamily(it.codec) } ?: video.firstOrNull()?.codec
        "DASH $family ${video.map { it.height }.distinct().joinToString("/")}p + ${audio.describe()}" + captions.describe()
    }
    is PlaybackPlan.AudioOnly -> "audio only: ${audio.describe()}" + captions.describe()
    is PlaybackPlan.Progressive -> "progressive stream" + captions.describe()
    is PlaybackPlan.Hls -> "HLS manifest"
    is PlaybackPlan.DashUrl -> "DASH manifest"
}

private fun List<CaptionTrack>.describe(): String = if (isEmpty()) "" else " + $size caption tracks"

private fun AudioStream.describe(): String =
    "audio itag $itag ${codec ?: container.name}" +
        (if (bitrate >= 1000) " ${bitrate / 1000} kbps" else "") + // some old videos report no bitrate
        (language?.let { " ($it)" } ?: "")
