package io.qbase.freetube.data.repository

import io.qbase.freetube.core.model.LocalPlaylist
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.db.LocalPlaylistDao
import io.qbase.freetube.data.db.LocalPlaylistEntity
import io.qbase.freetube.data.db.VideoColumns
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Playlists kept on the device. */
@Singleton
class LocalPlaylistRepository @Inject constructor(
    private val dao: LocalPlaylistDao,
) {
    fun observeAll(): Flow<List<LocalPlaylist>> =
        dao.observeAll().map { rows -> rows.map { LocalPlaylist(it.id, it.name, it.videoCount, it.thumbnailUrl) } }

    /** Null once the playlist is deleted. */
    fun observeName(id: Long): Flow<String?> = dao.observe(id).map { it?.name }

    fun observeVideos(id: Long): Flow<List<VideoSummary>> =
        dao.observeItems(id).map { rows -> rows.map { it.video.toSummary() } }

    /** Ids of the playlists that contain [videoId]. */
    fun observeContaining(videoId: String): Flow<Set<Long>> = dao.observeContaining(videoId).map { it.toSet() }

    suspend fun create(name: String): Long {
        val now = System.currentTimeMillis()
        return dao.insert(LocalPlaylistEntity(name = name.trim(), createdAt = now, updatedAt = now))
    }

    /** A new playlist named [name] holding [videos], in their order. Returns its id. */
    suspend fun createWith(name: String, videos: List<VideoSummary>): Long {
        val now = System.currentTimeMillis()
        return dao.insertWith(
            LocalPlaylistEntity(name = name.trim(), createdAt = now, updatedAt = now),
            videos.map(VideoColumns::of),
        )
    }

    suspend fun rename(id: Long, name: String) = dao.rename(id, name.trim(), System.currentTimeMillis())

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun add(id: Long, video: VideoSummary) = dao.append(id, VideoColumns.of(video), System.currentTimeMillis())

    suspend fun remove(id: Long, videoId: String) = dao.remove(id, videoId, System.currentTimeMillis())
}
