package io.qbase.freetube.download.ffmpeg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FfmpegCommandsTest {
    private val video = File("/cache/dl/1/video.part")
    private val audio = File("/cache/dl/1/audio.part")
    private val cover = File("/cache/dl/1/cover.jpg")
    private val out = File("/cache/dl/1/out:tmp")

    @Test
    fun `mux copies both streams into mp4 with faststart and tags`() {
        val args = FfmpegCommands.mux(video, audio, out, VideoContainer.MP4, TagMetadata(title = "A \"quoted\" title", artist = "Ch"))
        assertEquals(
            listOf(
                "-y", "-i", "file:/cache/dl/1/video.part", "-i", "file:/cache/dl/1/audio.part",
                "-map", "0:v:0", "-map", "1:a:0", "-c", "copy",
                "-map_metadata", "-1", "-metadata", "title=A \"quoted\" title", "-metadata", "artist=Ch",
                "-movflags", "+faststart",
                "-f", "mp4", "file:/cache/dl/1/out:tmp",
            ),
            args,
        )
    }

    @Test
    fun `mux into webm and mkv uses their muxers without faststart`() {
        val webm = FfmpegCommands.mux(video, audio, out, VideoContainer.WEBM)
        assertEquals(listOf("-f", "webm", "file:/cache/dl/1/out:tmp"), webm.takeLast(3))
        assertFalse("-movflags" in webm)
        assertEquals("matroska", FfmpegCommands.mux(video, audio, out, VideoContainer.MKV).let { it[it.size - 2] })
    }

    @Test
    fun `mux with captions converts them to mov_text in mp4`() {
        val vtt = File("/cache/dl/1/captions.vtt")
        val args = FfmpegCommands.mux(video, audio, out, VideoContainer.MP4, captions = SubtitleInput(vtt, "eng", "English"))
        assertEquals(
            listOf(
                "-y", "-i", "file:/cache/dl/1/video.part", "-i", "file:/cache/dl/1/audio.part", "-i", "file:/cache/dl/1/captions.vtt",
                "-map", "0:v:0", "-map", "1:a:0", "-map", "2:s:0", "-c", "copy",
                "-map_metadata", "-1",
                "-c:s", "mov_text", "-metadata:s:s:0", "language=eng", "-metadata:s:s:0", "title=English",
                "-movflags", "+faststart",
                "-f", "mp4", "file:/cache/dl/1/out:tmp",
            ),
            args,
        )
    }

    @Test
    fun `mux with captions keeps webvtt in webm and mkv, unknown language left out`() {
        val captions = SubtitleInput(File("/c.vtt"), null, null)
        for (container in listOf(VideoContainer.WEBM, VideoContainer.MKV)) {
            val args = FfmpegCommands.mux(video, audio, out, container, captions = captions)
            assertEquals(listOf("-c:s", "webvtt"), args.subList(args.indexOf("-c:s"), args.indexOf("-c:s") + 2))
            assertFalse("-metadata:s:s:0" in args)
        }
    }

    @Test
    fun `blank tags are left out`() {
        val args = FfmpegCommands.mux(video, audio, out, VideoContainer.MKV, TagMetadata(title = " ", date = "2024-10-24"))
        assertEquals(listOf("-metadata", "date=2024-10-24"), args.filterIndexed { i, a -> a == "-metadata" || args.getOrNull(i - 1) == "-metadata" })
    }

    @Test
    fun `mp3 transcode with cover writes id3v2 3 and cover tags`() {
        val args = FfmpegCommands.transcodeAudio(audio, out, AudioFormat.MP3, 192, TagMetadata(title = "T"), cover)
        assertEquals(
            listOf(
                "-y", "-i", "file:/cache/dl/1/audio.part", "-i", "file:/cache/dl/1/cover.jpg",
                "-map", "0:a:0", "-map", "1:v:0", "-c:v", "copy",
                "-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)",
                "-c:a", "libmp3lame", "-b:a", "192k",
                "-map_metadata", "-1", "-metadata", "title=T",
                "-id3v2_version", "3",
                "-f", "mp3", "file:/cache/dl/1/out:tmp",
            ),
            args,
        )
    }

    @Test
    fun `aac transcode attaches cover as mp4 cover art`() {
        val args = FfmpegCommands.transcodeAudio(audio, out, AudioFormat.AAC, 128, cover = cover)
        assertTrue(args.containsAll(listOf("-disposition:v:0", "attached_pic", "-c:a", "aac", "-b:a", "128k", "+faststart", "ipod")))
    }

    @Test
    fun `opus transcode ignores the cover and uses vbr`() {
        val args = FfmpegCommands.transcodeAudio(audio, out, AudioFormat.OPUS, 96, cover = cover)
        assertFalse(args.any { "cover" in it })
        assertEquals(
            listOf("-y", "-i", "file:/cache/dl/1/audio.part", "-map", "0:a:0", "-c:a", "libopus", "-b:a", "96k", "-vbr", "on", "-map_metadata", "-1", "-f", "opus", "file:/cache/dl/1/out:tmp"),
            args,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `absurd bitrate is rejected`() {
        FfmpegCommands.transcodeAudio(audio, out, AudioFormat.MP3, 5000)
    }

    @Test
    fun `copy audio keeps the codec and adds cover only to m4a`() {
        val m4a = FfmpegCommands.copyAudio(audio, out, OriginalAudio.M4A, cover = cover)
        assertTrue(m4a.containsAll(listOf("-c:a", "copy", "attached_pic", "ipod")))
        val opus = FfmpegCommands.copyAudio(audio, out, OriginalAudio.OPUS, cover = cover)
        assertEquals(
            listOf("-y", "-i", "file:/cache/dl/1/audio.part", "-map", "0:a:0", "-c:a", "copy", "-map_metadata", "-1", "-f", "opus", "file:/cache/dl/1/out:tmp"),
            opus,
        )
    }

    @Test
    fun `container follows the codecs`() {
        assertEquals(VideoContainer.MP4, VideoContainer.forCodecs("avc1.640028", "mp4a.40.2"))
        assertEquals(VideoContainer.MP4, VideoContainer.forCodecs("av01.0.08M.08", "mp4a.40.2"))
        assertEquals(VideoContainer.WEBM, VideoContainer.forCodecs("vp9", "opus"))
        assertEquals(VideoContainer.WEBM, VideoContainer.forCodecs("vp09.00.51.08", "opus"))
        assertEquals(VideoContainer.MKV, VideoContainer.forCodecs("avc1.4d401f", "opus"))
        assertEquals(VideoContainer.MKV, VideoContainer.forCodecs(null, null))
    }

    @Test
    fun `original audio format follows the codec`() {
        assertEquals(OriginalAudio.M4A, OriginalAudio.forCodec("mp4a.40.5"))
        assertEquals(OriginalAudio.OPUS, OriginalAudio.forCodec("opus"))
        assertEquals(OriginalAudio.OGG, OriginalAudio.forCodec("vorbis"))
    }
}
