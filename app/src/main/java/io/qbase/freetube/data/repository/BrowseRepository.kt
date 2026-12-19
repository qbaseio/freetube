package io.qbase.freetube.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import io.qbase.freetube.core.model.ChannelDetail
import io.qbase.freetube.core.model.ChannelTab
import io.qbase.freetube.core.model.ItemPage
import io.qbase.freetube.core.model.Kiosk
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.PageCursor
import io.qbase.freetube.core.model.PlaylistDetail
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.extractor.YoutubeExtractor
import io.qbase.freetube.data.repository.paging.CursorPagingSource
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Kiosks (Home), channels and playlists. */
@Singleton
class BrowseRepository @Inject constructor(
    private val extractor: YoutubeExtractor,
) {
    fun kiosk(kiosk: Kiosk): Flow<PagingData<ListItem>> = pager { extractor.kiosk(kiosk, it) }

    suspend fun channel(url: String): Outcome<ChannelDetail> = outcomeOf { extractor.channel(url) }

    fun channelTab(tab: ChannelTab): Flow<PagingData<ListItem>> = pager { extractor.channelTab(tab, it) }

    suspend fun playlist(url: String): Outcome<PlaylistDetail> = outcomeOf { extractor.playlist(url) }

    /** One further page of a playlist, for the player's queue (DESIGN.md §7.4). */
    suspend fun playlistPage(url: String, cursor: PageCursor): Outcome<ItemPage<ListItem>> =
        outcomeOf { extractor.playlistPage(url, cursor) }

    /** Every video of [playlist], paging through it from its first page (Save to library). */
    suspend fun allPlaylistVideos(playlist: PlaylistDetail): Outcome<List<VideoSummary>> = outcomeOf {
        collectPlaylistVideos(playlist.firstPage) { extractor.playlistPage(playlist.url, it) }
    }

    /** Videos of a playlist loaded with [playlist]; its first page is reused instead of fetched again. */
    fun playlistItems(playlist: PlaylistDetail): Flow<PagingData<ListItem>> = pager { cursor ->
        if (cursor == null) playlist.firstPage else extractor.playlistPage(playlist.url, cursor)
    }
}

internal fun pager(load: suspend (PageCursor?) -> ItemPage<ListItem>): Flow<PagingData<ListItem>> =
    Pager(
        // YouTube decides the page size; these only steer when the next page is requested.
        config = PagingConfig(pageSize = 20, prefetchDistance = 10, enablePlaceholders = false),
        pagingSourceFactory = { CursorPagingSource(keyOf = ListItem::url, loadPage = load) },
    ).flow
