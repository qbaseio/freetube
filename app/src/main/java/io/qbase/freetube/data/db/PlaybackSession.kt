package io.qbase.freetube.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

// The player's queue, kept so playback survives the service or the process being stopped (DESIGN.md §7.6).

/** One queue entry. The video id column holds the media id, which isn't a video id for some downloaded files. */
@Entity(tableName = "playback_queue")
data class PlaybackQueueEntity(
    @PrimaryKey val position: Int,
    @Embedded(prefix = "v_") val video: VideoColumns,
    /** The downloaded file this entry plays; null for a video streamed from YouTube. Never a stream URL. */
    @ColumnInfo(name = "file_uri") val fileUri: String?,
)

/** Where playback stopped in the queue; a single row ([ID]). */
@Entity(tableName = "playback_state")
data class PlaybackStateEntity(
    @PrimaryKey val id: Int = ID,
    @ColumnInfo(name = "current_index") val currentIndex: Int,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "repeat_mode") val repeatMode: Int,
    val shuffle: Boolean,
    /** The playlist the queue was started from; null when it isn't a playlist. */
    @ColumnInfo(name = "playlist_name") val playlistName: String?,
    @ColumnInfo(name = "playlist_uploader") val playlistUploader: String?,
    @ColumnInfo(name = "playlist_url") val playlistUrl: String?,
    @ColumnInfo(name = "playlist_count") val playlistCount: Long?,
) {
    companion object {
        const val ID = 0
    }
}

@Dao
interface PlaybackSessionDao {
    @Query("SELECT * FROM playback_queue ORDER BY position")
    suspend fun queue(): List<PlaybackQueueEntity>

    @Query("SELECT * FROM playback_state LIMIT 1")
    suspend fun state(): PlaybackStateEntity?

    @Upsert
    suspend fun setState(state: PlaybackStateEntity)

    @Insert
    suspend fun insertQueue(items: List<PlaybackQueueEntity>)

    @Query("DELETE FROM playback_queue")
    suspend fun clearQueue()

    @Query("DELETE FROM playback_state")
    suspend fun clearState()

    @Transaction
    suspend fun replace(items: List<PlaybackQueueEntity>, state: PlaybackStateEntity) {
        clearQueue()
        insertQueue(items)
        setState(state)
    }

    @Transaction
    suspend fun clear() {
        clearQueue()
        clearState()
    }
}
