package io.qbase.freetube.download

import io.qbase.freetube.core.logging.appLog
import io.qbase.freetube.core.logging.redactStreamUrls
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.data.db.DownloadDao
import io.qbase.freetube.data.db.DownloadEntity
import io.qbase.freetube.download.ffmpeg.FfmpegCommands
import io.qbase.freetube.download.ffmpeg.FfmpegException
import io.qbase.freetube.download.ffmpeg.FfmpegRunner
import io.qbase.freetube.download.ffmpeg.SubtitleInput
import io.qbase.freetube.download.ffmpeg.TagMetadata
import io.qbase.freetube.download.storage.DownloadExporter
import io.qbase.freetube.download.storage.DownloadFileNames
import io.qbase.freetube.download.storage.FolderAccessLostException
import io.qbase.freetube.download.storage.exportPlaylist
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException

/** Resolves a video's streams; [VideoRepository][io.qbase.freetube.data.repository.VideoRepository] in the app. */
fun interface StreamResolver {
    suspend fun resolve(videoId: String, forceRefresh: Boolean): Outcome<VideoDetail>
}

/** Options read from settings when a download runs. */
data class DownloadOptions(val embedThumbnail: Boolean, val embedMetadata: Boolean)

sealed interface DownloadResult {
    data class Completed(val title: String, val fileName: String) : DownloadResult
    /** A transient failure (network): the job should be rescheduled. */
    data object Retry : DownloadResult
    data class Failed(val title: String, val error: DownloadError) : DownloadResult
    /** The download was paused, canceled or removed: nothing to do. */
    data object NotRunnable : DownloadResult
}

/** What the job's notification shows. */
data class DownloadProgress(val title: String, val status: DownloadStatus, val fraction: Float?)

/**
 * Runs one download (DESIGN.md §6.4): resolve fresh stream URLs, fetch the streams into `<workDir>/<id>/`,
 * process them with ffmpeg, copy the result into the user's folder, clean up.
 *
 * Every step can be interrupted and run again: part files resume where they stopped, a processed file
 * (marked done) is not processed again, and status updates never override a pause or cancel.
 */
class DownloadEngine(
    private val dao: DownloadDao,
    private val resolver: StreamResolver,
    private val http: ChunkedHttpDownloader,
    private val ffmpeg: FfmpegRunner,
    private val exporter: DownloadExporter,
    private val options: suspend () -> DownloadOptions,
    private val workDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun run(id: Long, onProgress: (DownloadProgress) -> Unit = {}): DownloadResult {
        val download = dao.get(id) ?: return DownloadResult.NotRunnable
        if (download.status in setOf(DownloadStatus.PAUSED, DownloadStatus.CANCELED, DownloadStatus.COMPLETED)) {
            return DownloadResult.NotRunnable
        }
        val dir = File(workDir, id.toString()).apply { mkdirs() }
        return try {
            val output = processedOutput(dir) ?: produce(download, dir, onProgress)
            checkStillWanted(id)
            onProgress(DownloadProgress(download.title, DownloadStatus.PROCESSING, null))
            // Read the row again: the playlist may have been renamed while the download ran (§6.8).
            val playlist = exportPlaylist(dao.get(id) ?: download)
            val exported = exporter.export(
                output,
                playlist,
                DownloadFileNames.fileName(download.title, download.videoId, output.extension),
            )
            dao.setCompleted(id, exported.uri, exported.name, exported.size, clock())
            appLog.info("Download $id: completed")
            dir.deleteRecursively()
            DownloadResult.Completed(download.title, exported.name)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Stopped) {
            DownloadResult.NotRunnable
        } catch (e: Failure) {
            fail(download, e.error, e.message)
        } catch (_: FolderAccessLostException) {
            fail(download, DownloadError.FOLDER_ACCESS_LOST, null) // the processed file stays for a later export
        } catch (e: FfmpegException) {
            appLog.warning("Download $id: ffmpeg exited with ${e.exitCode}:\n${e.stderrTail}")
            fail(download, DownloadError.PROCESSING, e.message)
        } catch (e: IOException) {
            if (e.isNoSpace()) return fail(download, DownloadError.STORAGE_FULL, e.message)
            retry(download, e)
        }
    }

    /** A permanent failure found while producing the file. */
    private class Failure(val error: DownloadError, message: String?) : Exception(message)

    /** The user paused, canceled or removed the download while a step ran. */
    private class Stopped : Exception()

    /** Pausing also cancels the job, but the two race: check between steps too. */
    private suspend fun checkStillWanted(id: Long) {
        val status = dao.get(id)?.status
        if (status == null || status == DownloadStatus.PAUSED || status == DownloadStatus.CANCELED) throw Stopped()
    }

    /** Resolves, fetches and processes; returns the processed file. */
    private suspend fun produce(download: DownloadEntity, dir: File, onProgress: (DownloadProgress) -> Unit): File {
        val id = download.id
        val spec = DownloadSpec.fromJson(download.specJson)
        setStatus(id, DownloadStatus.RESOLVING)
        onProgress(DownloadProgress(download.title, DownloadStatus.RESOLVING, null))

        var refreshes = 0
        var detail = resolve(download, forceRefresh = false)
        while (true) {
            val plan = planDownload(detail.streams, spec) ?: throw Failure(DownloadError.NO_MATCHING_STREAM, null)
            if (spec is DownloadSpec.Video && spec.captionLanguage != null && (plan as? DownloadPlan.Mux)?.caption == null) {
                appLog.info("Download $id: no ${spec.captionLanguage} caption track any more, downloading without captions")
            }
            try {
                setStatus(id, DownloadStatus.DOWNLOADING)
                val parts = fetch(download, plan, dir, onProgress)
                checkStillWanted(id)
                setStatus(id, DownloadStatus.PROCESSING)
                return process(download, detail, plan, parts, dir, onProgress)
            } catch (e: UrlExpiredException) {
                // URLs expire after a few hours: resolve once more and continue from the bytes already on disk.
                if (refreshes++ >= 1) throw e
                detail = resolve(download, forceRefresh = true)
            }
        }
    }

    private suspend fun resolve(download: DownloadEntity, forceRefresh: Boolean): VideoDetail =
        when (val result = resolver.resolve(download.videoId, forceRefresh)) {
            is Outcome.Success -> result.value
            is Outcome.Failure ->
                if (result.error == AppError.Network) {
                    throw IOException("network unavailable while resolving")
                } else {
                    throw Failure(DownloadError.UNAVAILABLE, result.error.toString())
                }
        }

    private class Parts(val video: File?, val audio: File, val cover: File?, val captions: SubtitleInput? = null)

    private suspend fun fetch(download: DownloadEntity, plan: DownloadPlan, dir: File, onProgress: (DownloadProgress) -> Unit): Parts {
        val (video, audio) = when (plan) {
            is DownloadPlan.Mux -> plan.video to plan.audio
            is DownloadPlan.AudioCopy -> null to plan.audio
            is DownloadPlan.AudioTranscode -> null to plan.audio
        }
        // Part files are named by itag: if a re-resolve picks a different stream, the old partial file is dropped.
        val videoPart = video?.let { File(dir, "video-${it.itag}.part") }
        val audioPart = File(dir, "audio-${audio.itag}.part")
        dir.listFiles { f -> f.name.endsWith(".part") && f != videoPart && f != audioPart }?.forEach { it.delete() }

        val videoDone = AtomicLong(videoPart?.length() ?: 0)
        val audioDone = AtomicLong(audioPart.length())
        val videoTotal = AtomicLong(video?.contentLength ?: 0)
        val audioTotal = AtomicLong(audio.contentLength ?: 0)
        val lastWrite = AtomicLong(0)
        suspend fun report(force: Boolean = false) {
            val now = clock()
            if (!force && now - lastWrite.get() < PROGRESS_INTERVAL_MS) return
            lastWrite.set(now)
            val vt = videoTotal.get().takeIf { it > 0 }
            val at = audioTotal.get().takeIf { it > 0 }
            dao.setBytes(download.id, videoDone.get(), vt, audioDone.get(), at, now)
            val total = (vt ?: 0) + (at ?: 0)
            val fraction = if (total > 0 && (video == null || vt != null) && at != null) {
                ((videoDone.get() + audioDone.get()).toFloat() / total).coerceIn(0f, 1f)
            } else {
                null
            }
            onProgress(DownloadProgress(download.title, DownloadStatus.DOWNLOADING, fraction))
        }

        coroutineScope {
            val v = videoPart?.let { part ->
                async {
                    http.download(video.url, part, video.contentLength) { done, total ->
                        videoDone.set(done)
                        if (total > 0) videoTotal.set(total)
                        report()
                    }
                }
            }
            val a = async {
                http.download(audio.url, audioPart, audio.contentLength) { done, total ->
                    audioDone.set(done)
                    if (total > 0) audioTotal.set(total)
                    report()
                }
            }
            v?.await()
            a.await()
        }
        report(force = true)

        val cover = if (plan.supportsCover() && options().embedThumbnail) fetchCover(download, dir) else null
        val captions = (plan as? DownloadPlan.Mux)?.caption?.let { fetchCaptions(download, it, dir) }
        return Parts(videoPart, audioPart, cover, captions)
    }

    /**
     * Best effort, like the cover (DESIGN.md §16.4): a caption track that fails to download never fails the video.
     * Auto-generated tracks are rewritten without YouTube's roll-up repeats ([cleanAutoCaptionVtt]).
     */
    private suspend fun fetchCaptions(download: DownloadEntity, track: CaptionTrack, dir: File): SubtitleInput? {
        val file = File(dir, "captions.vtt")
        return try {
            file.delete()
            http.download(track.url, file)
            val text = file.readText()
            if (!text.startsWith("WEBVTT")) {
                appLog.warning("Download ${download.id}: caption track ${track.languageTag} isn't WebVTT, skipped")
                return null
            }
            if (track.isAutoGenerated) file.writeText(cleanAutoCaptionVtt(text))
            SubtitleInput(file, iso639Language(track.languageTag), track.name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            appLog.warning(redactStreamUrls("Download ${download.id}: caption track ${track.languageTag} failed: ${e.message}"))
            null
        }
    }

    /** Best effort: a missing or unusable thumbnail never fails the download. */
    private suspend fun fetchCover(download: DownloadEntity, dir: File): File? {
        val url = download.thumbnailUrl?.let(::jpegThumbnailUrl) ?: return null
        val file = File(dir, "cover.img")
        return try {
            file.delete()
            http.download(url, file)
            file.takeIf { it.isJpegOrPng() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            null
        }
    }

    private suspend fun process(
        download: DownloadEntity,
        detail: VideoDetail,
        plan: DownloadPlan,
        parts: Parts,
        dir: File,
        onProgress: (DownloadProgress) -> Unit,
    ): File {
        val extension = when (plan) {
            is DownloadPlan.Mux -> plan.container.extension
            is DownloadPlan.AudioCopy -> plan.format.extension
            is DownloadPlan.AudioTranscode -> plan.format.extension
        }
        val output = File(dir, "output.$extension")
        val tags = if (options().embedMetadata) {
            TagMetadata(
                title = download.title,
                artist = download.channel,
                date = detail.summary.uploadedAtEpochMs?.let(::isoDate),
                comment = "https://www.youtube.com/watch?v=${download.videoId}",
            )
        } else {
            TagMetadata()
        }
        val args = when (plan) {
            is DownloadPlan.Mux -> FfmpegCommands.mux(parts.video!!, parts.audio, output, plan.container, tags, parts.captions)
            is DownloadPlan.AudioCopy -> FfmpegCommands.copyAudio(parts.audio, output, plan.format, tags, parts.cover)
            is DownloadPlan.AudioTranscode ->
                FfmpegCommands.transcodeAudio(parts.audio, output, plan.format, plan.bitrateKbps, tags, parts.cover)
        }
        val durationMs = download.durationMs ?: detail.summary.durationSec?.times(1000)
        var lastWrite = 0L
        ffmpeg.run(args, durationMs).collect { progress ->
            val now = clock()
            if (progress.done || now - lastWrite >= PROGRESS_INTERVAL_MS) {
                lastWrite = now
                dao.setProcessProgress(download.id, progress.fraction ?: 0f, now)
                onProgress(DownloadProgress(download.title, DownloadStatus.PROCESSING, progress.fraction))
            }
        }
        // Mark the output complete, so an interrupted export doesn't process again.
        File(dir, DONE_MARKER).writeText(output.name)
        dir.listFiles { f -> f != output && f.name != DONE_MARKER }?.forEach { it.delete() }
        return output
    }

    private fun processedOutput(dir: File): File? {
        val marker = File(dir, DONE_MARKER)
        if (!marker.exists()) return null
        return File(dir, marker.readText().trim()).takeIf { it.exists() }
    }

    private suspend fun setStatus(id: Long, status: DownloadStatus) {
        appLog.info("Download $id: $status")
        dao.setStatusIfRunning(id, status, null, null, clock())
    }

    private suspend fun fail(download: DownloadEntity, error: DownloadError, message: String?): DownloadResult {
        appLog.warning(redactStreamUrls("Download ${download.id} (${download.videoId}) failed: $error${message?.let { ": $it" }.orEmpty()}"))
        dao.setStatusIfRunning(download.id, DownloadStatus.FAILED, error, message, clock())
        return DownloadResult.Failed(download.title, error)
    }

    private suspend fun retry(download: DownloadEntity, e: IOException): DownloadResult {
        val attempts = (dao.get(download.id)?.retryCount ?: 0) + 1
        if (attempts > MAX_RETRIES) return fail(download, DownloadError.NETWORK, e.message)
        appLog.info(redactStreamUrls("Download ${download.id}: waiting for the network (attempt $attempts): ${e.message}"))
        dao.incrementRetries(download.id)
        dao.setStatusIfRunning(download.id, DownloadStatus.WAITING_FOR_NETWORK, null, e.message, clock())
        return DownloadResult.Retry
    }

    private fun DownloadPlan.supportsCover() = when (this) {
        is DownloadPlan.Mux -> false
        is DownloadPlan.AudioCopy -> format.supportsCover
        is DownloadPlan.AudioTranscode -> format.supportsCover
    }

    private fun IOException.isNoSpace() = generateSequence<Throwable>(this) { it.cause }
        .any { it.message?.contains("ENOSPC") == true || it.message?.contains("No space left") == true }

    companion object {
        const val DONE_MARKER = "output.done"
        const val PROGRESS_INTERVAL_MS = 500L
        /** Network failures in a row before giving up; JobScheduler's backoff spaces the attempts out. */
        const val MAX_RETRIES = 8
    }
}

/** YouTube also serves thumbnails as WebP; ID3 and MP4 cover art need JPEG or PNG. */
internal fun jpegThumbnailUrl(url: String): String =
    url.replace("/vi_webp/", "/vi/").replace(Regex("""\.webp(?=$|\?)"""), ".jpg")

private fun File.isJpegOrPng(): Boolean {
    if (length() < 8) return false
    val head = inputStream().use { s -> ByteArray(4).also { s.read(it) } }
    val jpeg = head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte()
    val png = head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'N'.code.toByte() && head[3] == 'G'.code.toByte()
    return jpeg || png
}

private fun isoDate(epochMs: Long): String =
    java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
