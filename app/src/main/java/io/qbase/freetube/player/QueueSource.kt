package io.qbase.freetube.player

import android.os.Bundle
import androidx.media3.common.MediaMetadata
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.VideoSummary

/**
 * The playlist the queue was started from (DESIGN.md §7.4). It travels as the player's playlist metadata, so the
 * service (screen off) and every controller see the same context. [url] is null for a local playlist; [videoCount]
 * is YouTube's count, which can exceed the videos queued so far (the service appends further pages).
 */
data class PlaylistContext(
    val name: String,
    val uploader: String? = null,
    val url: String? = null,
    val videoCount: Long? = null,
)

object QueueSource {
    private const val EXTRA_IS_PLAYLIST = "freetube.is_playlist"
    private const val EXTRA_URL = "freetube.playlist_url"
    private const val EXTRA_COUNT = "freetube.playlist_count"

    fun metadata(playlist: PlaylistContext?): MediaMetadata {
        playlist ?: return MediaMetadata.EMPTY
        return MediaMetadata.Builder()
            .setTitle(playlist.name)
            .setArtist(playlist.uploader)
            .setExtras(
                Bundle().apply {
                    putBoolean(EXTRA_IS_PLAYLIST, true)
                    playlist.url?.let { putString(EXTRA_URL, it) }
                    playlist.videoCount?.let { putLong(EXTRA_COUNT, it) }
                },
            )
            .build()
    }

    /** The queue's playlist, or null when the queue isn't a playlist. */
    fun from(metadata: MediaMetadata): PlaylistContext? {
        val extras = metadata.extras ?: return null
        if (!extras.getBoolean(EXTRA_IS_PLAYLIST)) return null
        return PlaylistContext(
            name = metadata.title?.toString().orEmpty(),
            uploader = metadata.artist?.toString(),
            url = extras.getString(EXTRA_URL),
            videoCount = extras.takeIf { it.containsKey(EXTRA_COUNT) }?.getLong(EXTRA_COUNT),
        )
    }
}

/** "4/123": the current position in the playlist, over YouTube's count or, without one, the queue size. */
fun playlistPosition(currentIndex: Int, queueSize: Int, videoCount: Long?): String {
    val total = maxOf(videoCount ?: 0L, queueSize.toLong())
    return "${currentIndex + 1}/$total"
}

/**
 * Videos of a further playlist page to append to the queue (DESIGN.md §7.4): in playlist order, without those
 * queued already. Live streams and Shorts stay, unlike [pickAutoplayNext]: they belong to the playlist.
 */
fun pickPlaylistAppend(page: List<ListItem>, queuedIds: Set<String>): List<VideoSummary> =
    page.filterIsInstance<ListItem.Video>().map { it.video }.filter { it.id !in queuedIds }.distinctBy { it.id }

/** Whether the queue is close enough to its end to fetch the playlist's next page. */
fun needsPlaylistContinuation(currentIndex: Int, queueSize: Int): Boolean =
    currentIndex >= 0 && queueSize - 1 - currentIndex < PLAYLIST_PREFETCH_ITEMS

const val PLAYLIST_PREFETCH_ITEMS = 3
