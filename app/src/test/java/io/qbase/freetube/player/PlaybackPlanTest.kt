package io.qbase.freetube.player

import io.qbase.freetube.core.model.AudioStream
import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.core.model.Container
import io.qbase.freetube.core.model.RichText
import io.qbase.freetube.core.model.StreamSet
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.core.model.VideoStream
import io.qbase.freetube.core.model.VideoSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun video(
    itag: Int,
    height: Int,
    codec: String = "avc1.640028",
    container: Container = Container.MP4,
    fps: Int = 30,
    bitrate: Int = height * 1000,
    dashable: Boolean = true,
) = VideoStream(
    url = "https://example.com/v/$itag?a=1&b=2",
    itag = itag,
    container = container,
    codec = codec,
    width = height * 16 / 9,
    height = height,
    fps = fps,
    bitrate = bitrate,
    contentLength = 1_000_000,
    initRange = if (dashable) 0L..740L else null,
    indexRange = if (dashable) 741L..1500L else null,
)

internal fun audio(
    itag: Int,
    bitrate: Int,
    container: Container = Container.M4A,
    original: Boolean = true,
    dashable: Boolean = true,
) = AudioStream(
    url = "https://example.com/a/$itag",
    itag = itag,
    container = container,
    codec = if (container == Container.M4A) "mp4a.40.2" else "opus",
    bitrate = bitrate,
    sampleRate = 48_000,
    language = "en",
    isOriginalTrack = original,
    contentLength = 500_000,
    initRange = if (dashable) 0L..631L else null,
    indexRange = if (dashable) 632L..1000L else null,
)

internal fun caption(lang: String, auto: Boolean = false) =
    CaptionTrack("https://www.youtube.com/api/timedtext?lang=$lang&kind=${if (auto) "asr" else ""}&fmt=vtt", lang, "Lang $lang", auto)

class PlaybackPlanTest {
    private fun detail(
        videoOnly: List<VideoStream> = emptyList(),
        audioOnly: List<AudioStream> = emptyList(),
        muxed: List<VideoStream> = emptyList(),
        hls: String? = null,
        dash: String? = null,
        live: Boolean = false,
        durationSec: Long? = 212,
        captions: List<CaptionTrack> = emptyList(),
    ) = VideoDetail(
        summary = VideoSummary(
            id = "abc", title = "t", channelName = "c", channelUrl = null, thumbnailUrl = null,
            durationSec = durationSec, viewCount = null, uploadedText = null, uploadedAtEpochMs = null, isLive = live,
        ),
        description = RichText("", RichText.Format.PLAIN_TEXT),
        likeCount = null,
        channelAvatarUrl = null,
        streams = StreamSet(videoOnly, audioOnly, muxed, dash, hls, expiresAtEpochMs = 0, captions = captions),
        related = emptyList(),
        chapters = emptyList(),
    )

    @Test
    fun `codec family is recognised from codec strings`() {
        assertEquals(VideoCodecFamily.H264, codecFamily("avc1.4d401f"))
        assertEquals(VideoCodecFamily.VP9, codecFamily("vp9"))
        assertEquals(VideoCodecFamily.VP9, codecFamily("vp09.00.40.08"))
        assertEquals(VideoCodecFamily.AV1, codecFamily("AV01.0.08M.08"))
        assertNull(codecFamily("mp4a.40.2"))
        assertNull(codecFamily(null))
    }

    @Test
    fun `audio prefers original track, then bitrate, then m4a`() {
        val dubbed = audio(1, 256_000, original = false)
        val opus = audio(2, 160_000, Container.WEBM_AUDIO)
        val m4a = audio(3, 160_000)
        val low = audio(4, 64_000)
        assertEquals(m4a, selectAudio(listOf(dubbed, opus, m4a, low)))
    }

    @Test
    fun `audio without byte ranges is not usable`() {
        assertNull(selectAudio(listOf(audio(1, 128_000, dashable = false))))
        assertEquals(audio(2, 64_000), selectAudio(listOf(audio(1, 128_000, dashable = false), audio(2, 64_000))))
    }

    @Test
    fun `dubbed audio is used when no original track exists`() {
        val dubbed = audio(1, 128_000, original = false)
        assertEquals(dubbed, selectAudio(listOf(dubbed)))
    }

    @Test
    fun `h264 is chosen when it reaches the wanted height`() {
        val streams = listOf(
            video(137, 1080), video(136, 720), video(248, 1080, "vp9", Container.WEBM),
        )
        val result = selectVideoFamily(streams, setOf(VideoCodecFamily.VP9), 1080)
        assertEquals(listOf(137, 136), result.map { it.itag })
    }

    @Test
    fun `vp9 is chosen for heights h264 lacks when decoded in hardware`() {
        val streams = listOf(
            video(137, 1080), video(271, 1440, "vp9", Container.WEBM), video(248, 1080, "vp9", Container.WEBM),
        )
        assertEquals(listOf(271, 248), selectVideoFamily(streams, setOf(VideoCodecFamily.VP9), 1440).map { it.itag })
    }

    @Test
    fun `families without hardware decoding are skipped`() {
        val streams = listOf(video(137, 1080), video(271, 1440, "vp9", Container.WEBM))
        assertEquals(listOf(137), selectVideoFamily(streams, emptySet(), 1440).map { it.itag })
    }

    @Test
    fun `wanted height is capped at the best available`() {
        val streams = listOf(video(136, 720), video(247, 720, "vp9", Container.WEBM))
        // Target 2160 is not reachable anywhere, so H.264 at 720 is enough.
        assertEquals(listOf(136), selectVideoFamily(streams, setOf(VideoCodecFamily.VP9), 2160).map { it.itag })
    }

    @Test
    fun `streams are ordered by height, fps and bitrate`() {
        val streams = listOf(
            video(1, 720, fps = 30), video(2, 1080, fps = 30), video(3, 1080, fps = 60), video(4, 1080, fps = 60, bitrate = 1),
        )
        assertEquals(listOf(3, 4, 2, 1), selectVideoFamily(streams, emptySet(), 1080).map { it.itag })
    }

    @Test
    fun `undashable and unknown codec video is ignored`() {
        val streams = listOf(video(1, 1080, dashable = false), video(2, 720, codec = "hev1"))
        assertTrue(selectVideoFamily(streams, emptySet(), 1080).isEmpty())
    }

    @Test
    fun `regular video plays as merged dash`() {
        val plan = planPlayback(detail(listOf(video(137, 1080)), listOf(audio(140, 128_000))), emptySet(), 1080)
        assertEquals(PlaybackPlan.Dash(listOf(video(137, 1080)), audio(140, 128_000), 212), plan)
    }

    @Test
    fun `live video prefers hls`() {
        val plan = planPlayback(
            detail(listOf(video(137, 1080)), listOf(audio(140, 128_000)), hls = "h", dash = "d", live = true),
            emptySet(), 1080,
        )
        assertEquals(PlaybackPlan.Hls("h"), plan)
    }

    @Test
    fun `falls back to best muxed stream without dash audio`() {
        val muxed = listOf(video(18, 360), video(17, 144))
        val plan = planPlayback(detail(listOf(video(137, 1080)), muxed = muxed), emptySet(), 1080)
        assertEquals(PlaybackPlan.Progressive(muxed[0].url), plan)
    }

    @Test
    fun `unknown duration disables dash`() {
        val plan = planPlayback(
            detail(listOf(video(137, 1080)), listOf(audio(140, 128_000)), hls = "h", durationSec = null), emptySet(), 1080,
        )
        assertEquals(PlaybackPlan.Hls("h"), plan)
    }

    @Test
    fun `audio only when no video is usable`() {
        val plan = planPlayback(detail(audioOnly = listOf(audio(140, 128_000))), emptySet(), 1080)
        assertEquals(PlaybackPlan.AudioOnly(audio(140, 128_000), 212), plan)
    }

    @Test
    fun `caption tracks go with on-demand plans, not live`() {
        val captions = listOf(caption("en"), caption("en", auto = true))
        val dash = planPlayback(detail(listOf(video(137, 1080)), listOf(audio(140, 128_000)), captions = captions), emptySet(), 1080)
        assertEquals(captions, (dash as PlaybackPlan.Dash).captions)
        val progressive = planPlayback(detail(muxed = listOf(video(18, 360)), captions = captions), emptySet(), 1080)
        assertEquals(captions, (progressive as PlaybackPlan.Progressive).captions)
        val audioOnly = planPlayback(detail(audioOnly = listOf(audio(140, 128_000)), captions = captions), emptySet(), 1080)
        assertEquals(captions, (audioOnly as PlaybackPlan.AudioOnly).captions)
        assertEquals(PlaybackPlan.Hls("h"), planPlayback(detail(hls = "h", live = true, captions = captions), emptySet(), 1080))
    }

    @Test
    fun `nothing playable gives null`() {
        assertNull(planPlayback(detail(), emptySet(), 1080))
    }
}

class PlaybackPlanDescribeTest {
    @Test
    fun describesDashWithoutUrls() {
        val plan = PlaybackPlan.Dash(listOf(video(137, 1080), video(136, 720)), audio(140, 128_000), durationSec = 60)
        val text = plan.describe()
        assertEquals("DASH H264 1080/720p + audio itag 140 mp4a.40.2 128 kbps (en)", text)
        assertTrue("http" !in text)
        assertEquals("$text + 2 caption tracks", plan.copy(captions = listOf(caption("en"), caption("de"))).describe())
    }

    @Test
    fun describesUrlPlansWithoutUrls() {
        listOf(
            PlaybackPlan.Progressive("https://r1.googlevideo.com/videoplayback?ip=1"),
            PlaybackPlan.Hls("https://manifest.googlevideo.com/hls"),
            PlaybackPlan.DashUrl("https://manifest.googlevideo.com/dash"),
        ).forEach { assertTrue(it.describe(), "http" !in it.describe()) }
    }
}
