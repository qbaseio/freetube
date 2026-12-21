package io.qbase.freetube.download

import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.core.model.Container
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.RichText
import io.qbase.freetube.core.model.StreamSet
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.db.DownloadDao
import io.qbase.freetube.data.db.DownloadEntity
import io.qbase.freetube.data.prefs.AudioDownloadFormat
import io.qbase.freetube.download.ffmpeg.FfmpegException
import io.qbase.freetube.download.ffmpeg.FfmpegProgress
import io.qbase.freetube.download.ffmpeg.FfmpegRunner
import io.qbase.freetube.download.storage.DownloadExporter
import io.qbase.freetube.download.storage.ExportedFile
import io.qbase.freetube.download.storage.FolderAccessLostException
import io.qbase.freetube.player.VideoCodecFamily
import io.qbase.freetube.player.audio
import io.qbase.freetube.player.video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class DownloadEngineTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = RangeServer()
    private val dao = FakeDao()
    private val ffmpeg = FakeFfmpeg()
    private val exporter = FakeExporter()
    private val resolves = mutableListOf<Boolean>()
    private var resolveResult: (forceRefresh: Boolean) -> Outcome<VideoDetail> = { Outcome.Success(detail()) }

    private val videoBytes = Random(1).nextBytes(300_000)
    private val audioBytes = Random(2).nextBytes(80_000)
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(100)

    private val workDir get() = tmp.root.resolve("dl")
    private val engine by lazy {
        DownloadEngine(
            dao = dao,
            resolver = { _, refresh -> resolves += refresh; resolveResult(refresh) },
            http = ChunkedHttpDownloader(OkHttpClient(), Dispatchers.IO, chunkBytes = 100_000, retryDelayMs = 1),
            ffmpeg = ffmpeg,
            exporter = exporter,
            options = { DownloadOptions(embedThumbnail = true, embedMetadata = true) },
            workDir = workDir,
        )
    }

    init {
        server.files["/v"] = videoBytes
        server.files["/a"] = audioBytes
        server.files["/thumb.jpg"] = jpeg
    }

    @After fun tearDown() = server.close()

    private fun detail(videoPath: String = "/v", audioPath: String = "/a", captions: List<CaptionTrack> = emptyList()) = VideoDetail(
        summary = VideoSummary(
            id = "vid", title = "A title", channelName = "Chan", channelUrl = null, thumbnailUrl = server.url("/thumb.jpg"),
            durationSec = 10, viewCount = null, uploadedText = null, uploadedAtEpochMs = 1_700_000_000_000, isLive = false,
        ),
        description = RichText("", RichText.Format.PLAIN_TEXT),
        likeCount = null,
        channelAvatarUrl = null,
        streams = StreamSet(
            videoOnly = listOf(video(137, 1080).copy(url = server.url(videoPath), contentLength = null)),
            audioOnly = listOf(audio(140, 128_000).copy(url = server.url(audioPath), contentLength = null)),
            muxed = emptyList(), dashManifestUrl = null, hlsUrl = null, expiresAtEpochMs = 0, captions = captions,
        ),
        related = emptyList(),
        chapters = emptyList(),
    )

    private fun add(spec: DownloadSpec, status: DownloadStatus = DownloadStatus.QUEUED, playlist: String? = null): Long =
        dao.add(
            DownloadEntity(
                videoId = "vid", title = "A title", channel = "Chan", thumbnailUrl = server.url("/thumb.jpg"), durationMs = 10_000,
                kind = if (spec is DownloadSpec.Video) DownloadKind.VIDEO else DownloadKind.AUDIO,
                specJson = spec.toJson(), status = status, createdAt = 0, updatedAt = 0, playlist = playlist,
            ),
        )

    private val video1080 = DownloadSpec.Video(1080, 30, VideoCodecFamily.H264)

    @Test
    fun `video download is fetched, muxed, exported and cleaned up`() = runBlocking {
        val id = add(video1080)
        val statuses = mutableListOf<DownloadStatus>()
        val result = engine.run(id) { if (statuses.lastOrNull() != it.status) statuses += it.status }

        assertEquals(DownloadResult.Completed("A title", "A title [vid].mp4"), result)
        assertEquals(listOf(DownloadStatus.RESOLVING, DownloadStatus.DOWNLOADING, DownloadStatus.PROCESSING), statuses)
        // ffmpeg got both complete streams.
        val args = ffmpeg.calls.single()
        assertArrayEquals(videoBytes, ffmpeg.inputs[0])
        assertArrayEquals(audioBytes, ffmpeg.inputs[1])
        assertTrue(args.containsAll(listOf("-c", "copy", "title=A title", "artist=Chan", "date=2023-11-14", "-f", "mp4")))
        assertEquals("Video" to "A title [vid].mp4", exporter.exported.single()) // queued before M10: by kind

        val row = dao.rows.getValue(id)
        assertEquals(DownloadStatus.COMPLETED, row.status)
        assertEquals("content://out/A title [vid].mp4", row.outputUri)
        assertEquals(300_000L, row.videoBytesTotal)
        assertEquals(80_000L, row.audioBytesDone)
        assertFalse(File(workDir, "$id").exists())
    }

    @Test
    fun `the chosen caption track is embedded, auto-generated ones cleaned up`() = runBlocking {
        server.files["/en.vtt"] = AUTO_VTT.toByteArray()
        resolveResult = {
            Outcome.Success(
                detail(
                    captions = listOf(
                        CaptionTrack(server.url("/de.vtt"), "de", "German", false),
                        CaptionTrack(server.url("/en.vtt"), "en", "English", true),
                    ),
                ),
            )
        }
        val id = add(video1080.copy(captionLanguage = "en", captionAuto = true))
        assertTrue(engine.run(id) is DownloadResult.Completed)
        val args = ffmpeg.calls.single()
        assertTrue(args.containsAll(listOf("-map", "2:s:0", "-c:s", "mov_text", "language=eng", "title=English")))
        assertEquals(cleanAutoCaptionVtt(AUTO_VTT), String(ffmpeg.inputs[2]))
        assertFalse(File(workDir, "$id").exists())
    }

    @Test
    fun `a caption track that fails to download is left out`() = runBlocking {
        resolveResult = { Outcome.Success(detail(captions = listOf(CaptionTrack(server.url("/missing.vtt"), "en", "English", false)))) }
        val id = add(video1080.copy(captionLanguage = "en"))
        assertTrue(engine.run(id) is DownloadResult.Completed)
        assertFalse("2:s:0" in ffmpeg.calls.single())
        assertEquals(2, ffmpeg.inputs.size)
    }

    @Test
    fun `a download is exported into its playlist`() = runBlocking {
        val id = add(DownloadSpec.Audio(AudioDownloadFormat.M4A_ORIGINAL), playlist = "Audiobook")
        assertTrue(engine.run(id) is DownloadResult.Completed)
        assertEquals("Audiobook" to "A title [vid].m4a", exporter.exported.single())
    }

    @Test
    fun `a playlist renamed while the download runs is followed`() = runBlocking {
        val id = add(video1080, playlist = "Old")
        // The user renames the playlist while the streams download (DESIGN.md §6.8).
        dao.onSetBytes = { dao.retargetPlaylist("old", "New") }
        assertTrue(engine.run(id) is DownloadResult.Completed)
        assertEquals("New" to "A title [vid].mp4", exporter.exported.single())
    }

    @Test
    fun `mp3 download embeds the thumbnail as cover`() = runBlocking {
        val id = add(DownloadSpec.Audio(AudioDownloadFormat.MP3_192))
        assertTrue(engine.run(id) is DownloadResult.Completed)
        val args = ffmpeg.calls.single()
        assertTrue(args.containsAll(listOf("libmp3lame", "192k", "-map", "1:v:0")))
        assertTrue(args.any { it.endsWith("cover.img") })
        assertEquals("Audio" to "A title [vid].mp3", exporter.exported.single())
    }

    @Test
    fun `a thumbnail that is not jpeg or png is left out`() = runBlocking {
        server.files["/thumb.jpg"] = "<html>".toByteArray()
        val id = add(DownloadSpec.Audio(AudioDownloadFormat.MP3_192))
        assertTrue(engine.run(id) is DownloadResult.Completed)
        assertFalse(ffmpeg.calls.single().any { it.endsWith("cover.img") })
    }

    @Test
    fun `expired urls are resolved again and the download continues`() = runBlocking {
        server.statusOverride["/old-v"] = 403
        resolveResult = { refresh -> Outcome.Success(if (refresh) detail() else detail(videoPath = "/old-v")) }
        val id = add(video1080)

        assertTrue(engine.run(id) is DownloadResult.Completed)
        assertEquals(listOf(false, true), resolves)
    }

    @Test
    fun `a lost folder keeps the processed file and a later run only exports`() = runBlocking {
        exporter.lost = true
        val id = add(video1080)
        assertEquals(DownloadResult.Failed("A title", DownloadError.FOLDER_ACCESS_LOST), engine.run(id))
        assertEquals(DownloadStatus.FAILED, dao.rows.getValue(id).status)
        assertEquals(DownloadError.FOLDER_ACCESS_LOST, dao.rows.getValue(id).errorKind)
        assertTrue(File(workDir, "$id/output.mp4").exists())

        // The user picks a folder again; the download is retried.
        exporter.lost = false
        dao.setStatus(id, DownloadStatus.QUEUED, 0)
        server.requests.clear()
        assertTrue(engine.run(id) is DownloadResult.Completed)
        assertEquals("processed once", 1, ffmpeg.calls.size)
        assertTrue("nothing downloaded again", server.requests.isEmpty())
    }

    @Test
    fun `network failures ask for a retry, then give up`() = runBlocking {
        // Both streams fail: audio progress in parallel would reset the retry count (progress means the network
        // works), and whether it gets in before the video failure is a race.
        server.statusOverride["/v"] = 503
        server.statusOverride["/a"] = 503
        val id = add(video1080)
        repeat(DownloadEngine.MAX_RETRIES) {
            assertEquals(DownloadResult.Retry, engine.run(id))
            assertEquals(DownloadStatus.WAITING_FOR_NETWORK, dao.rows.getValue(id).status)
        }
        assertEquals(DownloadResult.Failed("A title", DownloadError.NETWORK), engine.run(id))
    }

    @Test
    fun `resolving offline asks for a retry`() = runBlocking {
        resolveResult = { Outcome.Failure(AppError.Network) }
        assertEquals(DownloadResult.Retry, engine.run(add(video1080)))
    }

    @Test
    fun `an unavailable video fails`() = runBlocking {
        resolveResult = { Outcome.Failure(AppError.Unavailable("private")) }
        val id = add(video1080)
        assertEquals(DownloadResult.Failed("A title", DownloadError.UNAVAILABLE), engine.run(id))
    }

    @Test
    fun `ffmpeg failure fails the download`() = runBlocking {
        ffmpeg.fail = true
        val id = add(video1080)
        assertEquals(DownloadResult.Failed("A title", DownloadError.PROCESSING), engine.run(id))
        assertTrue(dao.rows.getValue(id).errorMessage!!.contains("Invalid data"))
    }

    @Test
    fun `paused downloads do not run`() = runBlocking {
        assertEquals(DownloadResult.NotRunnable, engine.run(add(video1080, DownloadStatus.PAUSED)))
        assertTrue(resolves.isEmpty())
    }

    @Test
    fun `a pause during the download is not overwritten`() = runBlocking {
        val id = add(video1080)
        dao.onSetBytes = { dao.setStatus(id, DownloadStatus.PAUSED, 0) } // the user pauses mid-download
        assertEquals(DownloadResult.NotRunnable, engine.run(id))
        assertEquals(DownloadStatus.PAUSED, dao.rows.getValue(id).status)
        assertTrue("not processed", ffmpeg.calls.isEmpty())
        assertTrue("part files kept for resume", File(workDir, "$id").listFiles()!!.any { it.name.endsWith(".part") })
    }
}

private const val AUTO_VTT = "WEBVTT\nKind: captions\nLanguage: en\n\n" +
    "00:00:01.000 --> 00:00:03.000 align:start position:0%\n \nhello<00:00:01.500><c> there</c>\n\n" +
    "00:00:03.000 --> 00:00:03.010 align:start position:0%\nhello there\n \n\n" +
    "00:00:03.010 --> 00:00:05.000 align:start position:0%\nhello there\nworld<00:00:04.000><c> again</c>\n"

private class FakeFfmpeg : FfmpegRunner {
    val calls = mutableListOf<List<String>>()
    val inputs = mutableListOf<ByteArray>()
    var fail = false

    override fun run(args: List<String>, expectedDurationMs: Long?): Flow<FfmpegProgress> = flow {
        calls += args
        args.withIndex().filter { it.value == "-i" }.forEach { inputs += File(args[it.index + 1].removePrefix("file:")).readBytes() }
        if (fail) throw FfmpegException(1, "file:x: Invalid data found when processing input")
        emit(FfmpegProgress(5_000, 0.5f, 10f, false))
        File(args.last().removePrefix("file:")).writeBytes(ByteArray(1234))
        emit(FfmpegProgress(10_000, 1f, 10f, true))
    }
}

private class FakeExporter : DownloadExporter {
    var lost = false
    val exported = mutableListOf<Pair<String, String>>()

    override suspend fun export(source: File, playlist: String, displayName: String): ExportedFile {
        if (lost) throw FolderAccessLostException("revoked")
        exported += playlist to displayName
        return ExportedFile("content://out/$displayName", displayName, source.length())
    }
}

/** In-memory [DownloadDao] with the same status rules as the SQL. */
private class FakeDao : DownloadDao {
    val rows = linkedMapOf<Long, DownloadEntity>()
    private var nextId = 1L
    var onSetBytes: suspend () -> Unit = {}

    fun add(entity: DownloadEntity): Long = nextId++.also { rows[it] = entity.copy(id = it) }

    private fun change(id: Long, f: (DownloadEntity) -> DownloadEntity) {
        rows[id]?.let { rows[id] = f(it) }
    }

    override fun observeAll() = MutableStateFlow(rows.values.toList())
    override suspend fun get(id: Long) = rows[id]
    override suspend fun insert(download: DownloadEntity) = add(download)
    override suspend fun delete(id: Long) {
        rows.remove(id)
    }

    override suspend fun setStatusIfRunning(id: Long, status: DownloadStatus, errorKind: DownloadError?, errorMessage: String?, now: Long) =
        change(id) {
            if (it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.CANCELED) it
            else it.copy(status = status, errorKind = errorKind, errorMessage = errorMessage)
        }

    override suspend fun setStatus(id: Long, status: DownloadStatus, now: Long) =
        change(id) { it.copy(status = status, errorKind = null, errorMessage = null) }

    override suspend fun setBytes(id: Long, videoDone: Long, videoTotal: Long?, audioDone: Long, audioTotal: Long?, now: Long) {
        change(id) { it.copy(videoBytesDone = videoDone, videoBytesTotal = videoTotal, audioBytesDone = audioDone, audioBytesTotal = audioTotal, retryCount = 0) }
        onSetBytes()
    }

    override suspend fun setProcessProgress(id: Long, progress: Float, now: Long) = change(id) { it.copy(processProgress = progress) }
    override suspend fun incrementRetries(id: Long) = change(id) { it.copy(retryCount = it.retryCount + 1) }
    override suspend fun setCompleted(id: Long, uri: String, name: String, size: Long, now: Long) =
        change(id) { it.copy(status = DownloadStatus.COMPLETED, outputUri = uri, outputName = name, outputSize = size) }

    override suspend fun folderLostIds() = rows.values.filter { it.errorKind == DownloadError.FOLDER_ACCESS_LOST }.map { it.id }
    override suspend fun all() = rows.values.toList()
    override suspend fun setOutput(id: Long, uri: String, name: String, size: Long) =
        change(id) { it.copy(outputUri = uri, outputName = name, outputSize = size) }
    override suspend fun deleteAll(ids: List<Long>) {
        ids.forEach(rows::remove)
    }
    override suspend fun retargetPlaylist(from: String, to: String) {
        rows.values.filter { it.playlist.equals(from, ignoreCase = true) && it.status != DownloadStatus.COMPLETED }
            .forEach { row -> rows[row.id] = row.copy(playlist = to) }
    }
}
