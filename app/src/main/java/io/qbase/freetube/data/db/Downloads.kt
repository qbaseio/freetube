package io.qbase.freetube.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import io.qbase.freetube.download.DownloadError
import io.qbase.freetube.download.DownloadKind
import io.qbase.freetube.download.DownloadStatus
import kotlinx.coroutines.flow.Flow

/** One download (DESIGN.md §6.6). Byte counts are for the UI; the part files on disk are the source of truth for resuming. */
@Entity(tableName = "downloads", indices = [Index("status")])
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "video_id") val videoId: String,
    val title: String,
    val channel: String,
    @ColumnInfo(name = "thumbnail_url") val thumbnailUrl: String?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    val kind: DownloadKind,
    /** [io.qbase.freetube.download.DownloadSpec] as JSON. */
    @ColumnInfo(name = "spec_json") val specJson: String,
    val status: DownloadStatus,
    @ColumnInfo(name = "video_bytes_done") val videoBytesDone: Long = 0,
    @ColumnInfo(name = "video_bytes_total") val videoBytesTotal: Long? = null,
    @ColumnInfo(name = "audio_bytes_done") val audioBytesDone: Long = 0,
    @ColumnInfo(name = "audio_bytes_total") val audioBytesTotal: Long? = null,
    @ColumnInfo(name = "process_progress") val processProgress: Float = 0f,
    /** Document Uri of the finished file in the user's folder. */
    @ColumnInfo(name = "output_uri") val outputUri: String? = null,
    @ColumnInfo(name = "output_name") val outputName: String? = null,
    @ColumnInfo(name = "output_size") val outputSize: Long? = null,
    @ColumnInfo(name = "error_kind") val errorKind: DownloadError? = null,
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    /** Failed attempts in a row that were retried (network); reset on progress. */
    @ColumnInfo(name = "retry_count", defaultValue = "0") val retryCount: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** The download playlist (folder name) the file goes into; null for Unsorted (DESIGN.md §6.8). */
    val playlist: String? = null,
)

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY created_at DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: Long): DownloadEntity?

    @Insert
    suspend fun insert(download: DownloadEntity): Long

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: Long)

    /** Sets the status unless the user paused or canceled meanwhile (the job may still be winding down). */
    @Query(
        """UPDATE downloads SET status = :status, error_kind = :errorKind, error_message = :errorMessage, updated_at = :now
           WHERE id = :id AND status NOT IN ('PAUSED', 'CANCELED')""",
    )
    suspend fun setStatusIfRunning(id: Long, status: DownloadStatus, errorKind: DownloadError?, errorMessage: String?, now: Long)

    /** Sets the status from a user action (pause, resume, retry, cancel). */
    @Query("UPDATE downloads SET status = :status, error_kind = NULL, error_message = NULL, updated_at = :now WHERE id = :id")
    suspend fun setStatus(id: Long, status: DownloadStatus, now: Long)

    @Query(
        """UPDATE downloads SET video_bytes_done = :videoDone, video_bytes_total = :videoTotal,
           audio_bytes_done = :audioDone, audio_bytes_total = :audioTotal, retry_count = 0, updated_at = :now WHERE id = :id""",
    )
    suspend fun setBytes(id: Long, videoDone: Long, videoTotal: Long?, audioDone: Long, audioTotal: Long?, now: Long)

    @Query("UPDATE downloads SET process_progress = :progress, updated_at = :now WHERE id = :id")
    suspend fun setProcessProgress(id: Long, progress: Float, now: Long)

    @Query("UPDATE downloads SET retry_count = retry_count + 1 WHERE id = :id")
    suspend fun incrementRetries(id: Long)

    @Query(
        """UPDATE downloads SET status = 'COMPLETED', output_uri = :uri, output_name = :name, output_size = :size,
           process_progress = 1, error_kind = NULL, error_message = NULL, updated_at = :now WHERE id = :id""",
    )
    suspend fun setCompleted(id: Long, uri: String, name: String, size: Long, now: Long)

    @Query("SELECT id FROM downloads WHERE status = 'FAILED' AND error_kind = 'FOLDER_ACCESS_LOST'")
    suspend fun folderLostIds(): List<Long>

    @Query("SELECT * FROM downloads")
    suspend fun all(): List<DownloadEntity>

    /** A scan found a finished file somewhere else (renamed or moved, DESIGN.md §6.8). */
    @Query("UPDATE downloads SET output_uri = :uri, output_name = :name, output_size = :size WHERE id = :id")
    suspend fun setOutput(id: Long, uri: String, name: String, size: Long)

    @Query("DELETE FROM downloads WHERE id IN (:ids)")
    suspend fun deleteAll(ids: List<Long>)

    /** Unfinished downloads follow their playlist when it is renamed ([to] a name) or deleted ([to] null). */
    @Query("UPDATE downloads SET playlist = :to WHERE playlist = :from COLLATE NOCASE AND status != 'COMPLETED'")
    suspend fun retargetPlaylist(from: String, to: String?)
}
