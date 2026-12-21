package io.qbase.freetube.data.repository

import io.qbase.freetube.core.model.ItemPage
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.PageCursor
import io.qbase.freetube.core.model.VideoSummary

/** Most videos a playlist saved to the library keeps (YouTube playlists hold at most 5,000). */
const val SAVED_PLAYLIST_MAX_VIDEOS = 5_000

/**
 * The videos of a whole playlist, in order, from its [first] page and the pages [fetch] returns for the next
 * cursors. Other items are dropped, and so are repeated videos. Stops after [limit] videos.
 */
suspend fun collectPlaylistVideos(
    first: ItemPage<ListItem>,
    limit: Int = SAVED_PLAYLIST_MAX_VIDEOS,
    fetch: suspend (PageCursor) -> ItemPage<ListItem>,
): List<VideoSummary> {
    val videos = LinkedHashMap<String, VideoSummary>()
    var page = first
    while (true) {
        for (item in page.items) {
            if (item is ListItem.Video) videos.putIfAbsent(item.video.id, item.video)
            if (videos.size >= limit) return videos.values.toList()
        }
        page = fetch(page.next ?: break)
    }
    return videos.values.toList()
}
