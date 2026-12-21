package io.qbase.freetube.download

import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.core.model.Container
import io.qbase.freetube.core.model.StreamSet
import io.qbase.freetube.data.prefs.AudioDownloadFormat
import io.qbase.freetube.download.ffmpeg.AudioFormat
import io.qbase.freetube.download.ffmpeg.OriginalAudio
import io.qbase.freetube.download.ffmpeg.VideoContainer
import io.qbase.freetube.player.VideoCodecFamily
import io.qbase.freetube.player.audio
import io.qbase.freetube.player.video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadSelectionTest {
    private val h264 = listOf(video(137, 1080, fps = 30), video(299, 1080, fps = 60), video(136, 720))
    private val vp9 = listOf(video(248, 1080, "vp9", Container.WEBM), video(271, 1440, "vp9", Container.WEBM))
    private val av1 = listOf(video(399, 1080, "av01.0.08M.08", Container.MP4))
    private val m4a = audio(140, 128_000)
    private val opus = audio(251, 160_000, Container.WEBM_AUDIO)
    private val dubbed = audio(141, 256_000, original = false)
    private val streams = StreamSet(h264 + vp9 + av1, listOf(m4a, opus, dubbed), emptyList(), null, null, 0)

    private val en = CaptionTrack("u-en", "en", "English", false)
    private val enAuto = CaptionTrack("u-en-asr", "en", "English", true)
    private val de = CaptionTrack("u-de", "de", "German", false)

    @Test
    fun `the plan embeds the caption track the spec names`() {
        val withCaptions = streams.copy(captions = listOf(en, enAuto, de))
        val spec = DownloadSpec.Video(1080, 30, VideoCodecFamily.H264)
        assertNull((planDownload(withCaptions, spec) as DownloadPlan.Mux).caption)
        assertEquals(enAuto, (planDownload(withCaptions, spec.withCaption(enAuto)) as DownloadPlan.Mux).caption)
        assertEquals(de, (planDownload(withCaptions, spec.withCaption(de)) as DownloadPlan.Mux).caption)
        // The track's kind changed since: the same language in the other kind.
        assertEquals(en, selectCaption(listOf(en), spec.copy(captionLanguage = "en", captionAuto = true)))
        // The language is gone: no captions, not a failure.
        assertNull((planDownload(streams, spec.withCaption(de)) as DownloadPlan.Mux).caption)
    }

    @Test
    fun `the sheet preselects what the player would show, none while captions are off`() {
        val tracks = listOf(de, enAuto)
        assertNull(defaultDownloadCaption(tracks, captionsEnabled = false, preferredLanguage = "de", deviceLanguage = "en"))
        assertEquals(de, defaultDownloadCaption(tracks, captionsEnabled = true, preferredLanguage = "de", deviceLanguage = "en"))
        assertEquals(enAuto, defaultDownloadCaption(tracks, captionsEnabled = true, preferredLanguage = null, deviceLanguage = "en-US"))
    }

    @Test
    fun `specs stored before captions still parse`() {
        val old = DownloadSpec.fromJson("""{"type":"video","height":720,"fps":30,"codec":"H264"}""")
        assertEquals(DownloadSpec.Video(720, 30, VideoCodecFamily.H264), old)
        val spec = DownloadSpec.Video(720, 30, VideoCodecFamily.H264, "pt-BR", captionAuto = true)
        assertEquals(spec, DownloadSpec.fromJson(spec.toJson()))
    }

    @Test
    fun `video options list every height, fps and codec, best first`() {
        val options = videoDownloadOptions(streams, durationSec = 100)
        assertEquals(
            listOf(
                DownloadSpec.Video(1440, 30, VideoCodecFamily.VP9),
                DownloadSpec.Video(1080, 60, VideoCodecFamily.H264),
                DownloadSpec.Video(1080, 30, VideoCodecFamily.H264),
                DownloadSpec.Video(1080, 30, VideoCodecFamily.VP9),
                DownloadSpec.Video(1080, 30, VideoCodecFamily.AV1),
                DownloadSpec.Video(720, 30, VideoCodecFamily.H264),
            ),
            options.map { it.spec },
        )
        // Size = video content length + the audio that will be muxed in (AAC for H.264).
        assertEquals(1_000_000L + 500_000L, options[1].estimatedBytes)
    }

    @Test
    fun `h264 is muxed with aac into mp4`() {
        val plan = planDownload(streams, DownloadSpec.Video(1080, 60, VideoCodecFamily.H264)) as DownloadPlan.Mux
        assertEquals(299, plan.video.itag)
        assertEquals(140, plan.audio.itag)
        assertEquals(VideoContainer.MP4, plan.container)
    }

    @Test
    fun `vp9 is muxed with opus into webm`() {
        val plan = planDownload(streams, DownloadSpec.Video(1440, 30, VideoCodecFamily.VP9)) as DownloadPlan.Mux
        assertEquals(271, plan.video.itag)
        assertEquals(251, plan.audio.itag)
        assertEquals(VideoContainer.WEBM, plan.container)
    }

    @Test
    fun `a spec no longer offered falls back to the same height, then lower`() {
        // 1080p60 VP9 isn't offered: keep the codec (and so the container) at a lower frame rate.
        assertEquals(248, selectVideo(h264 + vp9, DownloadSpec.Video(1080, 60, VideoCodecFamily.VP9))?.itag)
        // No AV1 at all: same height in the most compatible codec, highest frame rate.
        assertEquals(299, selectVideo(h264 + vp9, DownloadSpec.Video(1080, 60, VideoCodecFamily.AV1))?.itag)
        // 2160p isn't offered at all: the best below it.
        assertEquals(271, selectVideo(h264 + vp9, DownloadSpec.Video(2160, 30, VideoCodecFamily.VP9))?.itag)
        assertNull(selectVideo(h264, DownloadSpec.Video(144, 30, VideoCodecFamily.H264)))
    }

    @Test
    fun `audio options offer the originals the video has, then conversions`() {
        val options = audioDownloadOptions(streams, durationSec = 100)
        assertEquals(AudioDownloadFormat.entries.toList(), options.map { it.spec.format })
        assertEquals(500_000L, options.first { it.spec.format == AudioDownloadFormat.M4A_ORIGINAL }.estimatedBytes)
        assertEquals(100L * 192_000 / 8, options.first { it.spec.format == AudioDownloadFormat.MP3_192 }.estimatedBytes)

        val noOpus = audioDownloadOptions(streams.copy(audioOnly = listOf(m4a)), 100).map { it.spec.format }
        assertEquals(false, AudioDownloadFormat.OPUS_ORIGINAL in noOpus)
    }

    @Test
    fun `audio plans copy originals and convert from the best original-language track`() {
        assertEquals(DownloadPlan.AudioCopy(m4a, OriginalAudio.M4A), planDownload(streams, DownloadSpec.Audio(AudioDownloadFormat.M4A_ORIGINAL)))
        assertEquals(DownloadPlan.AudioCopy(opus, OriginalAudio.OPUS), planDownload(streams, DownloadSpec.Audio(AudioDownloadFormat.OPUS_ORIGINAL)))
        // The dubbed track has the highest bitrate but isn't the original.
        assertEquals(DownloadPlan.AudioTranscode(opus, AudioFormat.MP3, 192), planDownload(streams, DownloadSpec.Audio(AudioDownloadFormat.MP3_192)))
    }

    @Test
    fun `no audio means no plan`() {
        assertNull(planDownload(streams.copy(audioOnly = emptyList()), DownloadSpec.Video(1080, 30, VideoCodecFamily.H264)))
        assertNull(planDownload(streams.copy(audioOnly = emptyList()), DownloadSpec.Audio(AudioDownloadFormat.MP3_320)))
    }

    @Test
    fun `spec survives a json round trip`() {
        val specs = listOf(DownloadSpec.Video(1080, 60, VideoCodecFamily.AV1), DownloadSpec.Audio(AudioDownloadFormat.OPUS_128))
        specs.forEach { assertEquals(it, DownloadSpec.fromJson(it.toJson())) }
        assertEquals("""{"type":"audio","format":"MP3_192"}""", DownloadSpec.Audio(AudioDownloadFormat.MP3_192).toJson())
    }

    @Test
    fun `webp thumbnails are swapped for jpeg`() {
        assertEquals("https://i.ytimg.com/vi/abc/hqdefault.jpg", jpegThumbnailUrl("https://i.ytimg.com/vi_webp/abc/hqdefault.webp"))
        assertEquals("https://i.ytimg.com/vi/abc/hq720.jpg?sqp=x", jpegThumbnailUrl("https://i.ytimg.com/vi/abc/hq720.jpg?sqp=x"))
    }

    private fun opt(height: Int, fps: Int, codec: VideoCodecFamily) = VideoDownloadOption(DownloadSpec.Video(height, fps, codec), null)

    @Test
    fun `default video picks the highest height within the limit, in the preferred codec`() {
        val options = listOf(
            opt(2160, 30, VideoCodecFamily.VP9),
            opt(1080, 60, VideoCodecFamily.VP9),
            opt(1080, 30, VideoCodecFamily.H264),
            opt(1080, 60, VideoCodecFamily.AV1),
            opt(720, 30, VideoCodecFamily.H264),
        )
        assertEquals(opt(1080, 30, VideoCodecFamily.H264), defaultVideoOption(options, 1080, VideoCodecFamily.H264))
        assertEquals(opt(1080, 60, VideoCodecFamily.AV1), defaultVideoOption(options, 1440, VideoCodecFamily.AV1))
        // 720p has no VP9: the most compatible codec there.
        assertEquals(opt(720, 30, VideoCodecFamily.H264), defaultVideoOption(options, 720, VideoCodecFamily.VP9))
    }

    @Test
    fun `default video falls back to the smallest when every option is taller`() {
        val options = listOf(opt(1080, 30, VideoCodecFamily.H264), opt(720, 30, VideoCodecFamily.VP9), opt(720, 30, VideoCodecFamily.H264))
        assertEquals(opt(720, 30, VideoCodecFamily.H264), defaultVideoOption(options, 144, VideoCodecFamily.H264))
        assertNull(defaultVideoOption(emptyList(), 1080, VideoCodecFamily.H264))
    }

    @Test
    fun `default audio is the chosen format, else the first offered`() {
        val options = listOf(AudioDownloadFormat.M4A_ORIGINAL, AudioDownloadFormat.MP3_192).map { AudioDownloadOption(DownloadSpec.Audio(it), null) }
        assertEquals(AudioDownloadFormat.MP3_192, defaultAudioOption(options, AudioDownloadFormat.MP3_192)?.spec?.format)
        assertEquals(AudioDownloadFormat.M4A_ORIGINAL, defaultAudioOption(options, AudioDownloadFormat.OPUS_ORIGINAL)?.spec?.format)
    }

    @Test
    fun `the sheet's choices hold every option, the defaults from Settings and the captions`() {
        val withCaptions = streams.copy(captions = listOf(en, de))
        val choices = downloadChoices(withCaptions, 60, 720, VideoCodecFamily.VP9, AudioDownloadFormat.OPUS_ORIGINAL)
        assertEquals(videoDownloadOptions(withCaptions, 60), choices.videoOptions)
        assertEquals(audioDownloadOptions(withCaptions, 60), choices.audioOptions)
        assertEquals(DownloadSpec.Video(720, 30, VideoCodecFamily.H264), choices.defaultVideo?.spec)
        assertEquals(AudioDownloadFormat.OPUS_ORIGINAL, choices.defaultAudio?.spec?.format)
        assertEquals(listOf(en, de), choices.captions)
    }

    @Test
    fun `a video without streams offers nothing`() {
        val choices = downloadChoices(StreamSet(emptyList(), emptyList(), emptyList(), null, null, 0), null, 1080, VideoCodecFamily.H264, AudioDownloadFormat.M4A_ORIGINAL)
        assertEquals(emptyList<VideoDownloadOption>(), choices.videoOptions)
        assertNull(choices.defaultVideo)
        assertNull(choices.defaultAudio)
    }

    @Test
    fun `a batch offers every height and audio format, with the Settings defaults`() {
        val choices = batchDownloadChoices(720, VideoCodecFamily.VP9, AudioDownloadFormat.MP3_192, listOf("vi", "en", "VI"))
        assertEquals(BATCH_HEIGHTS, choices.videoOptions.map { it.spec.height })
        assertEquals(setOf(VideoCodecFamily.VP9), choices.videoOptions.map { it.spec.codec }.toSet())
        assertEquals(720, choices.defaultVideo?.spec?.height)
        assertEquals(AudioDownloadFormat.entries, choices.audioOptions.map { it.spec.format })
        assertEquals(AudioDownloadFormat.MP3_192, choices.defaultAudio?.spec?.format)
        assertEquals(listOf("vi", "en"), choices.captions.map { it.languageTag })
        assertNull(choices.videoOptions.first().estimatedBytes)
    }

    @Test
    fun `a batch height takes each video's best stream at or below it`() {
        // 60 fps asked: the 1080p30 H.264 stream is the best at that height and codec.
        val spec = DownloadSpec.Video(1080, 60, VideoCodecFamily.H264)
        assertEquals(1080, (planDownload(streams, spec) as DownloadPlan.Mux).video.height)
        // No 2160p here: the best below it.
        val tall = DownloadSpec.Video(2160, 60, VideoCodecFamily.H264)
        assertEquals(1440, (planDownload(streams, tall) as DownloadPlan.Mux).video.height)
    }
}
