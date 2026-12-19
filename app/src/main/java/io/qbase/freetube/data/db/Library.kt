package io.qbase.freetube.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.qbase.freetube.core.model.VideoSummary
import kotlinx.coroutines.flow.Flow

// Library tables (M5, DESIGN.md §5.4): subscriptions, their cached uploads, watch history, local playlists.

/** The video fields stored with feed, history and playlist rows, so lists show without a network call. */
data class VideoColumns(
    @ColumnInfo(name = "video_id") val videoId: String,
    val title: String,
    @ColumnInfo(name = "channel_name") val channelName: String,
    @ColumnInfo(name = "channel_url") val channelUrl: String?,
    @ColumnInfo(name = "thumbnail_url") val thumbnailUrl: String?,
    @ColumnInfo(name = "duration_sec") val durationSec: Long?,
    @ColumnInfo(name = "view_count") val viewCount: Long?,
    @ColumnInfo(name = "uploaded_at") val uploadedAt: Long?,
    @ColumnInfo(name = "is_live") val isLive: Boolean,
    @ColumnInfo(name = "is_short") val isShort: Boolean,
) {
    fun toSummary() = VideoSummary(
        id = videoId,
        title = title,
        channelName = channelName,
        channelUrl = channelUrl,
        thumbnailUrl = thumbnailUrl,
        durationSec = durationSec,
        viewCount = viewCount,
        uploadedText = null,
        uploadedAtEpochMs = uploadedAt,
        isLive = isLive,
        isShort = isShort,
    )

    companion object {
        fun of(video: VideoSummary) = VideoColumns(
            videoId = video.id,
            title = video.title,
            channelName = video.channelName,
            channelUrl = video.channelUrl,
            thumbnailUrl = video.thumbnailUrl,
            durationSec = video.durationSec,
            viewCount = video.viewCount,
            uploadedAt = video.uploadedAtEpochMs,
            isLive = video.isLive,
            isShort = video.isShort,
        )
    }
}

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val url: String,
    val name: String,
    @ColumnInfo(name = "avatar_url") val avatarUrl: String?,
    @ColumnInfo(name = "subscribed_at") val subscribedAt: Long,
    /** When the channel's uploads were last fetched successfully; null = never. */
    @ColumnInfo(name = "refreshed_at") val refreshedAt: Long? = null,
)

/** Latest uploads of subscribed channels. [subscriptionUrl] is the owning subscription, not the uploader field. */
@Entity(tableName = "feed_videos", indices = [Index("subscription_url"), Index("v_uploaded_at")])
data class FeedVideoEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "subscription_url") val subscriptionUrl: String,
    @Embedded(prefix = "v_") val video: VideoColumns,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
)

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions")
    suspend fun all(): List<SubscriptionEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE url = :url)")
    fun observeIsSubscribed(url: String): Flow<Boolean>

    @Query("SELECT COUNT(*) FROM subscriptions")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(subscription: SubscriptionEntity)

    @Query("UPDATE subscriptions SET name = :name, avatar_url = :avatarUrl WHERE url = :url")
    suspend fun updateChannel(url: String, name: String, avatarUrl: String?)

    @Query("UPDATE subscriptions SET refreshed_at = :at WHERE url = :url")
    suspend fun setRefreshedAt(url: String, at: Long)

    @Query("DELETE FROM subscriptions WHERE url = :url")
    suspend fun delete(url: String)

    @Query("DELETE FROM feed_videos WHERE subscription_url = :url")
    suspend fun deleteFeed(url: String)

    @Transaction
    suspend fun unsubscribe(url: String) {
        delete(url)
        deleteFeed(url)
    }
}

@Dao
interface FeedDao {
    /** Newest first; only channels still subscribed (a refresh may finish after an unsubscribe). */
    @Query(
        """
        SELECT f.* FROM feed_videos f INNER JOIN subscriptions s ON s.url = f.subscription_url
        ORDER BY f.v_uploaded_at DESC LIMIT :limit
        """,
    )
    fun observeLatest(limit: Int): Flow<List<FeedVideoEntity>>

    @Upsert
    suspend fun upsert(videos: List<FeedVideoEntity>)

    @Query("DELETE FROM feed_videos WHERE subscription_url = :url AND id NOT IN (:keep)")
    suspend fun deleteOthers(url: String, keep: List<String>)

    /** Replaces a channel's cached uploads with the latest fetch. */
    @Transaction
    suspend fun replaceChannel(url: String, videos: List<FeedVideoEntity>) {
        deleteOthers(url, videos.map { it.id })
        upsert(videos)
    }
}

@Entity(tableName = "watch_history", indices = [Index("watched_at")])
data class HistoryEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @Embedded(prefix = "v_") val video: VideoColumns,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "watched_at") val watchedAt: Long,
)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM watch_history ORDER BY watched_at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntity>>

    @Query("SELECT position_ms FROM watch_history WHERE id = :videoId")
    suspend fun position(videoId: String): Long?

    @Upsert
    suspend fun upsert(entry: HistoryEntity)

    @Query("DELETE FROM watch_history WHERE id = :videoId")
    suspend fun delete(videoId: String)

    @Query("DELETE FROM watch_history")
    suspend fun clear()

    /** Keeps the newest [keep] entries. */
    @Query("DELETE FROM watch_history WHERE id NOT IN (SELECT id FROM watch_history ORDER BY watched_at DESC LIMIT :keep)")
    suspend fun trim(keep: Int)
}

@Entity(tableName = "local_playlists")
data class LocalPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "local_playlist_items",
    foreignKeys = [
        ForeignKey(
            entity = LocalPlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlist_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["playlist_id", "v_video_id"], unique = true)],
)
data class LocalPlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "playlist_id") val playlistId: Long,
    /** Sort order inside the playlist; gaps are fine. */
    val position: Int,
    @Embedded(prefix = "v_") val video: VideoColumns,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

/** A playlist row with what the playlist list shows. */
data class LocalPlaylistRow(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "video_count") val videoCount: Int,
    @ColumnInfo(name = "thumbnail_url") val thumbnailUrl: String?,
)

@Dao
interface LocalPlaylistDao {
    @Query(
        """
        SELECT p.id, p.name,
            (SELECT COUNT(*) FROM local_playlist_items i WHERE i.playlist_id = p.id) AS video_count,
            (SELECT i.v_thumbnail_url FROM local_playlist_items i WHERE i.playlist_id = p.id
                ORDER BY i.position LIMIT 1) AS thumbnail_url
        FROM local_playlists p ORDER BY p.updated_at DESC
        """,
    )
    fun observeAll(): Flow<List<LocalPlaylistRow>>

    @Query("SELECT * FROM local_playlists WHERE id = :id")
    fun observe(id: Long): Flow<LocalPlaylistEntity?>

    @Query("SELECT * FROM local_playlist_items WHERE playlist_id = :id ORDER BY position")
    fun observeItems(id: Long): Flow<List<LocalPlaylistItemEntity>>

    @Query("SELECT playlist_id FROM local_playlist_items WHERE v_video_id = :videoId")
    fun observeContaining(videoId: String): Flow<List<Long>>

    @Insert
    suspend fun insert(playlist: LocalPlaylistEntity): Long

    /** Inserts [playlist] with [videos] as its items, in one transaction. */
    @Transaction
    suspend fun insertWith(playlist: LocalPlaylistEntity, videos: List<VideoColumns>): Long {
        val id = insert(playlist)
        videos.forEachIndexed { position, video ->
            insertItem(LocalPlaylistItemEntity(playlistId = id, position = position, video = video, addedAt = playlist.createdAt))
        }
        return id
    }

    @Query("UPDATE local_playlists SET name = :name, updated_at = :at WHERE id = :id")
    suspend fun rename(id: Long, name: String, at: Long)

    @Query("UPDATE local_playlists SET updated_at = :at WHERE id = :id")
    suspend fun touch(id: Long, at: Long)

    @Query("DELETE FROM local_playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("DELETE FROM local_playlist_items WHERE playlist_id = :id")
    suspend fun deleteItems(id: Long)

    /** Deletes the items explicitly too, so this doesn't depend on SQLite's foreign-key setting. */
    @Transaction
    suspend fun delete(id: Long) {
        deleteItems(id)
        deletePlaylist(id)
    }

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM local_playlist_items WHERE playlist_id = :id")
    suspend fun nextPosition(id: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItem(item: LocalPlaylistItemEntity): Long

    @Query("DELETE FROM local_playlist_items WHERE playlist_id = :id AND v_video_id = :videoId")
    suspend fun deleteItem(id: Long, videoId: String)

    /** Appends a video; adding one that is already in the playlist does nothing. */
    @Transaction
    suspend fun append(id: Long, video: VideoColumns, at: Long) {
        insertItem(LocalPlaylistItemEntity(playlistId = id, position = nextPosition(id), video = video, addedAt = at))
        touch(id, at)
    }

    @Transaction
    suspend fun remove(id: Long, videoId: String, at: Long) {
        deleteItem(id, videoId)
        touch(id, at)
    }
}
