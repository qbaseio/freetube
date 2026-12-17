package io.qbase.freetube.data.repository

import androidx.core.net.toUri
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.core.util.IoDispatcher
import io.qbase.freetube.data.db.DownloadDao
import io.qbase.freetube.data.db.DownloadEntity
import io.qbase.freetube.di.DownloadWorkDir
import io.qbase.freetube.download.DownloadKind
import io.qbase.freetube.download.DownloadScheduler
import io.qbase.freetube.download.DownloadSpec
import io.qbase.freetube.download.DownloadStatus
import io.qbase.freetube.download.storage.DownloadFolder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Downloads as the UI sees them, and the user's actions on them. Must be called while the UI is visible (§6.5). */
@Singleton
class DownloadRepository @Inject constructor(
    private val dao: DownloadDao,
    private val scheduler: DownloadScheduler,
    private val folder: DownloadFolder,
    @param:DownloadWorkDir private val workDir: File,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    val downloads: Flow<List<DownloadEntity>> = dao.observeAll()

    /** Queues a download into [playlist], a folder name in Download/FreeTube; every download has one (DESIGN.md §6.8). */
    suspend fun enqueue(video: VideoSummary, spec: DownloadSpec, estimatedBytes: Long?, playlist: String): Long {
        val now = System.currentTimeMillis()
        val id = dao.insert(
            DownloadEntity(
                videoId = video.id,
                title = video.title,
                channel = video.channelName,
                thumbnailUrl = video.thumbnailUrl,
                durationMs = video.durationSec?.times(1000),
                kind = if (spec is DownloadSpec.Video) DownloadKind.VIDEO else DownloadKind.AUDIO,
                specJson = spec.toJson(),
                status = DownloadStatus.QUEUED,
                createdAt = now,
                updatedAt = now,
                playlist = playlist,
            ),
        )
        scheduler.schedule(id, estimatedBytes)
        return id
    }

    suspend fun pause(id: Long) {
        dao.setStatus(id, DownloadStatus.PAUSED, System.currentTimeMillis())
        scheduler.cancel(id)
    }

    /** Resumes a paused download or retries a failed one; partial and processed files are reused. */
    suspend fun resume(id: Long) {
        dao.setStatus(id, DownloadStatus.QUEUED, System.currentTimeMillis())
        scheduler.schedule(id, null)
    }

    /** Retries every download that failed because the folder was unusable (after the user picked one again). */
    suspend fun retryFolderFailures() = dao.folderLostIds().forEach { resume(it) }

    /** Stops the download and forgets it, deleting its temporary files. */
    suspend fun cancel(id: Long) {
        dao.setStatus(id, DownloadStatus.CANCELED, System.currentTimeMillis())
        scheduler.cancel(id)
        withContext(io) { File(workDir, id.toString()).deleteRecursively() }
        dao.delete(id)
    }

    /** Removes a finished or failed download from the list; with [deleteFile], also deletes the file from the folder. */
    suspend fun remove(download: DownloadEntity, deleteFile: Boolean) {
        if (deleteFile) download.outputUri?.let { folder.delete(it.toUri()) }
        cancel(download.id)
    }

    suspend fun fileExists(download: DownloadEntity): Boolean =
        download.outputUri?.let { folder.exists(it.toUri()) } == true
}
