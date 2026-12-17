package io.qbase.freetube.download.ffmpeg

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Runs the shipped ffmpeg binary on fixture files made on the device (DESIGN.md §12, M3). */
@RunWith(AndroidJUnit4::class)
class FfmpegDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val binary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
    private val runner = ProcessFfmpegRunner(binary, Dispatchers.IO)
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = File(context.cacheDir, "ffmpeg-test").apply { deleteRecursively(); mkdirs() }
        Log.i(TAG, "ABI ${Build.SUPPORTED_ABIS.first()}, binary $binary (${binary.length()} bytes)")
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun run(args: List<String>, durationMs: Long?): List<FfmpegProgress> = runBlocking {
        val start = System.nanoTime()
        runner.run(args, durationMs).toList().also {
            Log.i(TAG, "${args.last()}: ${(System.nanoTime() - start) / 1_000_000} ms, ${it.size} reports")
        }
    }

    private fun mimes(file: File): List<String> {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.path)
        return (0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!! }
            .also { extractor.release() }
    }

    private fun durationMs(file: File): Long = MediaMetadataRetriever().run {
        setDataSource(file.path)
        extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong().also { release() }
    }

    private fun title(file: File): String? = MediaMetadataRetriever().run {
        setDataSource(file.path)
        extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).also { release() }
    }

    private fun assertDuration(expectedMs: Long, file: File) {
        val actual = durationMs(file)
        assertTrue("duration $actual ms, expected ~$expectedMs", abs(actual - expectedMs) < 300)
    }

    private fun File.containsAscii(text: String) = readBytes().toString(Charsets.ISO_8859_1).contains(text)

    @Test
    fun binaryRunsAndReportsItsBuild() {
        assertTrue("missing $binary", binary.canExecute())
        val process = ProcessBuilder(binary.path, "-hide_banner", "-buildconf").redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor())
        assertTrue(text, text.contains("--enable-libmp3lame") && text.contains("--enable-libopus"))
    }

    @Test
    fun muxesH264AndAacIntoMp4() {
        val video = Fixtures.h264Mp4(File(dir, "video.mp4"), 3)
        val audio = Fixtures.aacM4a(File(dir, "audio.m4a"), 3)
        val out = File(dir, "out.mp4")
        val progress = run(FfmpegCommands.mux(video, audio, out, VideoContainer.MP4, TagMetadata(title = "Fixture ✓", artist = "Test")), 3_000)

        assertTrue(progress.last().done)
        assertEquals(listOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_AUDIO_AAC), mimes(out).sorted().reversed())
        assertDuration(3_000, out)
        assertEquals("Fixture ✓", title(out))
    }

    @Test
    fun muxesVp9AndOpusIntoWebm() {
        val video = Fixtures.vp9Webm(File(dir, "video.webm"), 3)
        val audio = Fixtures.opusWebm(File(dir, "audio.webm"), 3)
        val out = File(dir, "out.webm")
        run(FfmpegCommands.mux(video, audio, out, VideoContainer.WEBM), 3_000)

        assertEquals(setOf(MediaFormat.MIMETYPE_VIDEO_VP9, MediaFormat.MIMETYPE_AUDIO_OPUS), mimes(out).toSet())
        assertDuration(3_000, out)
    }

    @Test
    fun muxesMixedCodecsIntoMkv() {
        val video = Fixtures.h264Mp4(File(dir, "video.mp4"), 2)
        val audio = Fixtures.opusWebm(File(dir, "audio.webm"), 2)
        val out = File(dir, "out.mkv")
        run(FfmpegCommands.mux(video, audio, out, VideoContainer.forCodecs("avc1.42c01e", "opus")), 2_000)

        assertEquals(setOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_AUDIO_OPUS), mimes(out).toSet())
    }

    @Test
    fun transcodesToMp3WithCover() {
        val audio = Fixtures.aacM4a(File(dir, "audio.m4a"), 4)
        val cover = Fixtures.jpeg(File(dir, "cover.jpg"))
        val out = File(dir, "out.mp3")
        val progress = run(FfmpegCommands.transcodeAudio(audio, out, AudioFormat.MP3, 192, TagMetadata(title = "Song"), cover), 4_000)

        assertTrue(progress.last().done)
        assertEquals(listOf(MediaFormat.MIMETYPE_AUDIO_MPEG), mimes(out))
        assertDuration(4_000, out)
        assertTrue("ID3v2 tag", out.readBytes().copyOf(3).contentEquals("ID3".toByteArray()))
        assertTrue("cover frame", out.containsAscii("APIC"))
        assertEquals("Song", title(out))
    }

    @Test
    fun transcodesOpusToAacWithCover() {
        val audio = Fixtures.opusWebm(File(dir, "audio.webm"), 3)
        val cover = Fixtures.jpeg(File(dir, "cover.jpg"))
        val out = File(dir, "out.m4a")
        run(FfmpegCommands.transcodeAudio(audio, out, AudioFormat.AAC, 128, cover = cover), 3_000)

        assertTrue(MediaFormat.MIMETYPE_AUDIO_AAC in mimes(out))
        assertDuration(3_000, out)
        assertTrue("cover atom", out.containsAscii("covr"))
    }

    @Test
    fun transcodesAacToOpus() {
        val audio = Fixtures.aacM4a(File(dir, "audio.m4a"), 3)
        val out = File(dir, "out.opus")
        run(FfmpegCommands.transcodeAudio(audio, out, AudioFormat.OPUS, 96), 3_000)

        assertEquals(listOf(MediaFormat.MIMETYPE_AUDIO_OPUS), mimes(out))
        assertDuration(3_000, out)
    }

    @Test
    fun rewrapsWebmOpusAsOggWithoutReencoding() {
        val audio = Fixtures.opusWebm(File(dir, "audio.webm"), 3)
        val out = File(dir, "out.opus")
        run(FfmpegCommands.copyAudio(audio, out, OriginalAudio.forCodec("opus"), TagMetadata(title = "Original")), 3_000)

        assertEquals(listOf(MediaFormat.MIMETYPE_AUDIO_OPUS), mimes(out))
        assertDuration(3_000, out)
    }

    @Test
    fun badInputFailsWithLog() {
        val junk = File(dir, "junk.mp4").apply { writeText("not media") }
        try {
            run(FfmpegCommands.transcodeAudio(junk, File(dir, "out.mp3"), AudioFormat.MP3, 128), null)
            fail("expected FfmpegException")
        } catch (e: FfmpegException) {
            Log.i(TAG, "expected failure: ${e.message}")
            assertTrue(e.exitCode != 0)
            assertTrue(e.stderrTail, e.stderrTail.contains("junk.mp4"))
        }
    }

    @Test
    fun cancellingStopsTheProcess() = runBlocking {
        val audio = Fixtures.aacM4a(File(dir, "long.m4a"), 60)
        runner.run(FfmpegCommands.transcodeAudio(audio, File(dir, "out.mp3"), AudioFormat.MP3, 320), 60_000).first()
        val left = File("/proc").listFiles().orEmpty().filter { proc ->
            runCatching { File(proc, "cmdline").readText().contains("libffmpeg.so") }.getOrDefault(false)
        }
        assertEquals("ffmpeg processes left: $left", 0, left.size)
    }

    private companion object {
        const val TAG = "FfmpegDeviceTest"
    }
}
