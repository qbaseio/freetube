package io.qbase.freetube.download

import io.qbase.freetube.core.model.AudioStream
import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.core.model.StreamSet
import io.qbase.freetube.core.model.VideoStream
import io.qbase.freetube.data.prefs.AudioDownloadFormat
import io.qbase.freetube.download.ffmpeg.AudioFormat
import io.qbase.freetube.download.ffmpeg.OriginalAudio
import io.qbase.freetube.download.ffmpeg.VideoContainer
import io.qbase.freetube.player.CaptionChoice
import io.qbase.freetube.player.Captions
import io.qbase.freetube.player.VideoCodecFamily
import io.qbase.freetube.player.pickCaptionTrack
import io.qbase.freetube.player.codecFamily

/** One row of the download sheet's Video tab. */
data class VideoDownloadOption(val spec: DownloadSpec.Video, val estimatedBytes: Long?)

/** One row of the download sheet's Audio tab. */
data class AudioDownloadOption(val spec: DownloadSpec.Audio, val estimatedBytes: Long?)

/** The streams and processing for one download, picked from a fresh [StreamSet] by [planDownload]. */
sealed interface DownloadPlan {
    data class Mux(
        val video: VideoStream,
        val audio: AudioStream,
        val container: VideoContainer,
        /** The caption track to embed; null for none, or when the video no longer has the one asked for. */
        val caption: CaptionTrack? = null,
    ) : DownloadPlan

    data class AudioCopy(val audio: AudioStream, val format: OriginalAudio) : DownloadPlan

    data class AudioTranscode(val audio: AudioStream, val format: AudioFormat, val bitrateKbps: Int) : DownloadPlan
}

/**
 * Video choices: every height/fps/codec the video offers, best first. Sizes add the audio stream that would be muxed in.
 */
fun videoDownloadOptions(streams: StreamSet, durationSec: Long?): List<VideoDownloadOption> =
    streams.videoOnly
        .mapNotNull { v -> codecFamily(v.codec)?.let { family -> DownloadSpec.Video(v.height, v.fps, family) to v } }
        .groupBy({ it.first }, { it.second })
        .map { (spec, candidates) ->
            val video = candidates.maxBy { it.bitrate }
            val audio = audioForVideo(streams.audioOnly, spec.codec)
            VideoDownloadOption(spec, sizeOf(video.contentLength, video.bitrate, durationSec)?.plus(audio?.let { sizeOf(it.contentLength, it.bitrate, durationSec) } ?: 0))
        }
        .sortedWith(
            compareByDescending<VideoDownloadOption> { it.spec.height }
                .thenByDescending { it.spec.fps }
                .thenBy { it.spec.codec.ordinal },
        )

/** Audio choices: the original formats the video has, then every conversion (DESIGN.md §6.2). */
fun audioDownloadOptions(streams: StreamSet, durationSec: Long?): List<AudioDownloadOption> =
    AudioDownloadFormat.entries.mapNotNull { format ->
        when (val plan = planAudio(streams.audioOnly, format)) {
            null -> null
            is DownloadPlan.AudioCopy -> AudioDownloadOption(
                DownloadSpec.Audio(format),
                sizeOf(plan.audio.contentLength, plan.audio.bitrate, durationSec),
            )
            is DownloadPlan.AudioTranscode -> AudioDownloadOption(
                DownloadSpec.Audio(format),
                durationSec?.let { it * plan.bitrateKbps * 1000 / 8 },
            )
            is DownloadPlan.Mux -> null
        }
    }

/**
 * The option the Settings defaults choose (DESIGN.md §10): the highest height up to [maxHeight], in [codec] if that
 * height has it (else the most compatible codec), at the highest fps. If every option is taller, the smallest one.
 */
fun defaultVideoOption(options: List<VideoDownloadOption>, maxHeight: Int, codec: VideoCodecFamily): VideoDownloadOption? {
    val fits = options.filter { it.spec.height <= maxHeight }
    val height = fits.maxOfOrNull { it.spec.height } ?: options.minOfOrNull { it.spec.height } ?: return null
    return options.filter { it.spec.height == height }.minWithOrNull(
        compareBy<VideoDownloadOption> { if (it.spec.codec == codec) 0 else 1 }
            .thenByDescending { it.spec.fps }
            .thenBy { it.spec.codec.ordinal },
    )
}

/** The audio option in the default [format], or the first offered (the original M4A) if the video lacks it. */
fun defaultAudioOption(options: List<AudioDownloadOption>, format: AudioDownloadFormat): AudioDownloadOption? =
    options.firstOrNull { it.spec.format == format } ?: options.firstOrNull()

/** Picks streams for [spec] from a freshly resolved [streams]; null if nothing fits. */
fun planDownload(streams: StreamSet, spec: DownloadSpec): DownloadPlan? = when (spec) {
    is DownloadSpec.Video -> {
        val video = selectVideo(streams.videoOnly, spec)
        val audio = video?.let { audioForVideo(streams.audioOnly, codecFamily(it.codec)) }
        if (video != null && audio != null) {
            DownloadPlan.Mux(video, audio, VideoContainer.forCodecs(video.codec, audio.codec), selectCaption(streams.captions, spec))
        } else {
            null
        }
    }
    is DownloadSpec.Audio -> planAudio(streams.audioOnly, spec.format)
}

/**
 * The download sheet's preselected caption track: what the player would show (the remembered language, else the
 * device language, [pickCaptionTrack]) while captions are on; none while they're off.
 */
fun defaultDownloadCaption(
    captions: List<CaptionTrack>,
    captionsEnabled: Boolean,
    preferredLanguage: String?,
    deviceLanguage: String,
): CaptionTrack? {
    if (!captionsEnabled) return null
    val choices = captions.associateBy { CaptionChoice(Captions.trackId(it), it.languageTag, it.isAutoGenerated) }
    return pickCaptionTrack(choices.keys.toList(), preferredLanguage, deviceLanguage)?.let(choices::getValue)
}

/** [this] option, embedding [caption] (none when null). */
fun DownloadSpec.Video.withCaption(caption: CaptionTrack?): DownloadSpec.Video =
    copy(captionLanguage = caption?.languageTag, captionAuto = caption?.isAutoGenerated == true)

/** The caption track [spec] asks for: same language and kind, else the same language in the other kind. */
internal fun selectCaption(captions: List<CaptionTrack>, spec: DownloadSpec.Video): CaptionTrack? {
    val language = spec.captionLanguage ?: return null
    val inLanguage = captions.filter { it.languageTag.equals(language, ignoreCase = true) }
    return inLanguage.firstOrNull { it.isAutoGenerated == spec.captionAuto } ?: inLanguage.firstOrNull()
}

/**
 * The exact height/fps/codec if offered; otherwise the same height in another codec (most compatible first),
 * then the best stream below the height. Streams change between resolves, so a saved spec must still find one.
 */
internal fun selectVideo(video: List<VideoStream>, spec: DownloadSpec.Video): VideoStream? {
    val known = video.filter { codecFamily(it.codec) != null }
    val byQuality = compareBy<VideoStream> { it.height }.thenBy { it.fps }.thenBy { it.bitrate }
    return known.filter { it.height == spec.height && it.fps == spec.fps && codecFamily(it.codec) == spec.codec }.maxWithOrNull(byQuality)
        ?: known.filter { it.height == spec.height && codecFamily(it.codec) == spec.codec }.maxWithOrNull(byQuality)
        ?: known.filter { it.height == spec.height }.minWithOrNull(
            compareBy<VideoStream> { codecFamily(it.codec)!!.ordinal }.thenByDescending { it.fps }.thenByDescending { it.bitrate },
        )
        ?: known.filter { it.height < spec.height }.maxWithOrNull(byQuality)
}

/** AAC for H.264 (→ MP4); Opus for VP9/AV1 (→ WebM). Falls back to any audio. */
internal fun audioForVideo(audio: List<AudioStream>, family: VideoCodecFamily?): AudioStream? {
    val wantAac = family == VideoCodecFamily.H264 || family == null
    return bestAudio(audio.filter { it.isAac() == wantAac }) ?: bestAudio(audio)
}

private fun planAudio(audio: List<AudioStream>, format: AudioDownloadFormat): DownloadPlan? {
    fun transcode(target: AudioFormat, kbps: Int) = bestAudio(audio)?.let { DownloadPlan.AudioTranscode(it, target, kbps) }
    return when (format) {
        AudioDownloadFormat.M4A_ORIGINAL -> bestAudio(audio.filter { it.isAac() })?.let { DownloadPlan.AudioCopy(it, OriginalAudio.M4A) }
        AudioDownloadFormat.OPUS_ORIGINAL -> bestAudio(audio.filter { it.codec?.lowercase()?.startsWith("opus") == true })
            ?.let { DownloadPlan.AudioCopy(it, OriginalAudio.OPUS) }
        AudioDownloadFormat.MP3_128 -> transcode(AudioFormat.MP3, 128)
        AudioDownloadFormat.MP3_192 -> transcode(AudioFormat.MP3, 192)
        AudioDownloadFormat.MP3_256 -> transcode(AudioFormat.MP3, 256)
        AudioDownloadFormat.MP3_320 -> transcode(AudioFormat.MP3, 320)
        AudioDownloadFormat.AAC_96 -> transcode(AudioFormat.AAC, 96)
        AudioDownloadFormat.AAC_128 -> transcode(AudioFormat.AAC, 128)
        AudioDownloadFormat.AAC_192 -> transcode(AudioFormat.AAC, 192)
        AudioDownloadFormat.AAC_256 -> transcode(AudioFormat.AAC, 256)
        AudioDownloadFormat.OPUS_64 -> transcode(AudioFormat.OPUS, 64)
        AudioDownloadFormat.OPUS_96 -> transcode(AudioFormat.OPUS, 96)
        AudioDownloadFormat.OPUS_128 -> transcode(AudioFormat.OPUS, 128)
        AudioDownloadFormat.OPUS_160 -> transcode(AudioFormat.OPUS, 160)
    }
}

/** Highest bitrate, original language track first (dubbed tracks only if nothing else). */
private fun bestAudio(audio: List<AudioStream>): AudioStream? =
    audio.filter { it.isOriginalTrack }.ifEmpty { audio }.maxByOrNull { it.bitrate }

private fun AudioStream.isAac() = codec?.lowercase()?.startsWith("mp4a") == true

private fun sizeOf(contentLength: Long?, bitrate: Int, durationSec: Long?): Long? =
    contentLength ?: durationSec?.takeIf { bitrate > 0 }?.let { it * bitrate / 8 }

/** Everything the download sheet offers for one video (DESIGN.md §6.2), defaults included. */
data class DownloadChoices(
    val videoOptions: List<VideoDownloadOption>,
    val audioOptions: List<AudioDownloadOption>,
    /** The options the download defaults in Settings pick; listed first in the sheet. */
    val defaultVideo: VideoDownloadOption?,
    val defaultAudio: AudioDownloadOption?,
    val captions: List<CaptionTrack>,
)

/** The sheet's choices for [streams], with the defaults from Settings ([maxHeight], [codec], [audioFormat]). */
fun downloadChoices(
    streams: StreamSet,
    durationSec: Long?,
    maxHeight: Int,
    codec: VideoCodecFamily,
    audioFormat: AudioDownloadFormat,
): DownloadChoices {
    val video = videoDownloadOptions(streams, durationSec)
    val audio = audioDownloadOptions(streams, durationSec)
    return DownloadChoices(
        videoOptions = video,
        audioOptions = audio,
        defaultVideo = defaultVideoOption(video, maxHeight, codec),
        defaultAudio = defaultAudioOption(audio, audioFormat),
        captions = streams.captions,
    )
}

/** The heights a playlist batch offers; each video falls back to its best height below the one chosen. */
val BATCH_HEIGHTS = listOf(2160, 1440, 1080, 720, 480, 360, 240, 144)

/**
 * The download sheet's choices for a playlist batch (DESIGN.md §6.2), whose videos' streams aren't loaded: every
 * height in [codec] and every audio format, without sizes, the Settings defaults first. A height asks for 60 fps,
 * so a video gets its best frame rate at that height ([selectVideo]); a missing height or codec falls back the same
 * way. [captionLanguages] become language-only tracks: a video without that language gets none.
 */
fun batchDownloadChoices(
    maxHeight: Int,
    codec: VideoCodecFamily,
    audioFormat: AudioDownloadFormat,
    captionLanguages: List<String>,
): DownloadChoices {
    val video = BATCH_HEIGHTS.map { VideoDownloadOption(DownloadSpec.Video(it, BATCH_FPS, codec), null) }
    val audio = AudioDownloadFormat.entries.map { AudioDownloadOption(DownloadSpec.Audio(it), null) }
    return DownloadChoices(
        videoOptions = video,
        audioOptions = audio,
        defaultVideo = defaultVideoOption(video, maxHeight, codec),
        defaultAudio = defaultAudioOption(audio, audioFormat),
        captions = captionLanguages.distinctBy { it.lowercase() }.map { CaptionTrack("", it, it, false) },
    )
}

private const val BATCH_FPS = 60
