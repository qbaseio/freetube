package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.ChannelDetail
import io.qbase.freetube.core.model.ChannelTab
import io.qbase.freetube.core.model.ChannelTabKind
import io.qbase.freetube.core.model.ItemPage
import io.qbase.freetube.core.model.Kiosk
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.OpaqueRef
import io.qbase.freetube.core.model.PageCursor
import io.qbase.freetube.core.model.PlaylistDetail
import io.qbase.freetube.core.model.SearchFilter
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.core.util.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList.YouTube
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.feed.FeedInfo
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.Serializable
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Entry point to NewPipeExtractor. Extractor calls block, so every call switches to [io].
 * Methods throw; callers map exceptions with [toAppError].
 *
 * Paged methods take the cursor returned by the previous page, or null for the first page.
 */
@Singleton
class YoutubeExtractor @Inject constructor(
    private val downloader: Downloader,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) {
    /** Must run once, before any other call. [io.qbase.freetube.FreeTubeApp] calls it at startup. */
    fun init(locale: Locale = Locale.getDefault()) {
        val country = locale.country.takeIf { it.length == 2 }?.let(::ContentCountry) ?: ContentCountry.DEFAULT
        NewPipe.init(downloader, Localization.fromLocale(locale), country)
    }

    suspend fun getVideoDetail(videoId: String): VideoDetail = withContext(io) {
        StreamInfo.getInfo(YouTube, YoutubeLinks.watchUrl(videoId))
            .toVideoDetail(nowEpochMs = System.currentTimeMillis())
    }

    suspend fun kiosk(kiosk: Kiosk, cursor: PageCursor?): ItemPage<ListItem> = withContext(io) {
        when (val source = kiosk.source) {
            is KioskSource.NewPipeKiosk -> if (cursor == null) {
                val extractor = YouTube.kioskList.getExtractorById(source.id, null)
                extractor.fetchPage()
                val info = KioskInfo.getInfo(extractor)
                itemPage(info.relatedItems, info.nextPage) { KioskPage(info.url, it) }
            } else {
                val state = cursor.value as KioskPage
                val page = KioskInfo.getMoreItems(YouTube, state.url, state.page)
                itemPage(page.items, page.nextPage) { KioskPage(state.url, it) }
            }
            is KioskSource.Playlist -> if (cursor == null) {
                val info = PlaylistInfo.getInfo(YouTube, source.url)
                itemPage(info.relatedItems, info.nextPage) { it }
            } else {
                val page = PlaylistInfo.getMoreItems(YouTube, source.url, cursor.value as Page)
                itemPage(page.items, page.nextPage) { it }
            }
            is KioskSource.Search -> searchPage(
                YouTube.searchQHFactory.fromQuery(source.query, listOf(SearchFilter.VIDEOS.contentFilter), ""),
                cursor,
            )
            is KioskSource.ChannelVideos -> tabPage(
                YouTube.channelTabLHFactory.fromQuery("channel/${source.channelId}", listOf(ChannelTabs.VIDEOS), ""),
                cursor,
            )
        }
    }

    suspend fun search(query: String, filter: SearchFilter, cursor: PageCursor?): ItemPage<ListItem> =
        withContext(io) {
            searchPage(YouTube.searchQHFactory.fromQuery(query, listOf(filter.contentFilter), ""), cursor)
        }

    /** Blocking: call on [io]. */
    private fun searchPage(handler: SearchQueryHandler, cursor: PageCursor?): ItemPage<ListItem> =
        if (cursor == null) {
            val info = SearchInfo.getInfo(YouTube, handler)
            itemPage(info.relatedItems, info.nextPage) { it }
        } else {
            val page = SearchInfo.getMoreItems(YouTube, handler, cursor.value as Page)
            itemPage(page.items, page.nextPage) { it }
        }

    suspend fun searchSuggestions(query: String): List<String> = withContext(io) {
        YouTube.suggestionExtractor.suggestionList(query)
    }

    suspend fun channel(url: String): ChannelDetail = withContext(io) {
        val info = ChannelInfo.getInfo(YouTube, url)
        ChannelDetail(
            url = info.url,
            name = info.name,
            avatarUrl = info.avatars.bestUrl(maxWidth = 240),
            bannerUrl = info.banners.bestUrl(maxWidth = 1280),
            subscriberCount = info.subscriberCount.takeIf { it >= 0 },
            description = info.description?.takeIf { it.isNotBlank() },
            isVerified = info.isVerified,
            tabs = info.tabs.mapNotNull { handler ->
                handler.contentFilters.firstOrNull()?.toTabKind()?.let { ChannelTab(it, OpaqueRef(handler)) }
            },
        )
    }

    suspend fun channelTab(tab: ChannelTab, cursor: PageCursor?): ItemPage<ListItem> = withContext(io) {
        tabPage(tab.ref.value as ListLinkHandler, cursor)
    }

    /** Blocking: call on [io]. */
    private fun tabPage(handler: ListLinkHandler, cursor: PageCursor?): ItemPage<ListItem> =
        if (cursor == null) {
            val info = ChannelTabInfo.getInfo(YouTube, handler)
            itemPage(info.relatedItems, info.nextPage) { it }
        } else {
            val page = ChannelTabInfo.getMoreItems(YouTube, handler, cursor.value as Page)
            itemPage(page.items, page.nextPage) { it }
        }

    /**
     * Latest uploads of a channel for the subscriptions feed (newest first, about 15).
     * Uses the channel's RSS feed: one small request, but no durations. If the feed fails, falls back to the
     * first page of the channel's Videos tab.
     */
    suspend fun channelUploads(channelUrl: String): List<VideoSummary> = withContext(io) {
        val fromFeed = runCatching { FeedInfo.getInfo(YouTube, channelUrl) }
            .getOrNull()
            ?.takeIf { it.errors.isEmpty() }
            ?.relatedItems
            ?.mapNotNull { it.toVideoSummary()?.withoutFeedDateText() }
        if (fromFeed != null) return@withContext fromFeed
        val info = ChannelInfo.getInfo(YouTube, channelUrl)
        val videosTab = info.tabs.firstOrNull { it.contentFilters.firstOrNull() == ChannelTabs.VIDEOS }
            ?: return@withContext emptyList()
        ChannelTabInfo.getInfo(YouTube, videosTab).relatedItems
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { it.toVideoSummary() }
    }

    /** Playlist header plus its first page of videos; later pages come from [playlistPage]. */
    suspend fun playlist(url: String): PlaylistDetail = withContext(io) {
        val info = PlaylistInfo.getInfo(YouTube, url)
        PlaylistDetail(
            url = info.url,
            name = info.name,
            thumbnailUrl = info.thumbnails.bestUrl(maxWidth = 720),
            uploaderName = info.uploaderName?.takeIf { it.isNotBlank() },
            uploaderUrl = info.uploaderUrl?.takeIf { it.isNotBlank() },
            videoCount = info.streamCount.takeIf { it >= 0 },
            description = info.description.toDomain(),
            firstPage = itemPage(info.relatedItems, info.nextPage) { it },
        )
    }

    suspend fun playlistPage(url: String, cursor: PageCursor): ItemPage<ListItem> = withContext(io) {
        val page = PlaylistInfo.getMoreItems(YouTube, url, cursor.value as Page)
        itemPage(page.items, page.nextPage) { it }
    }

    private inline fun itemPage(
        items: List<InfoItem>,
        next: Page?,
        wrap: (Page) -> Serializable,
    ): ItemPage<ListItem> = ItemPage(
        items = items.mapNotNull { it.toListItem() },
        next = next?.takeIf { Page.isValid(it) }?.let { PageCursor(wrap(it)) },
    )

    private class KioskPage(val url: String, val page: Page) : Serializable
}

/** Where a Home chip's videos come from (DESIGN.md §5.1, Home). */
private sealed interface KioskSource {
    /** A kiosk from NewPipe's YouTube kiosk list. */
    data class NewPipeKiosk(val id: String) : KioskSource

    data class Playlist(val url: String) : KioskSource

    /** Video results of a YouTube search, in YouTube's order. */
    data class Search(val query: String) : KioskSource

    /** The Videos tab of a channel, newest first. */
    data class ChannelVideos(val channelId: String) : KioskSource
}

/**
 * NewPipe's `trending_music` and `trending_movies_and_shows` kiosks read YouTube Charts, which answers them with
 * HTTP 403 (seen 2026-12-17); NewPipe then reports an empty list instead of an error. Its
 * `trending_podcasts_episodes` kiosk reads youtube.com/podcasts, which YouTube removed (404, and the browse request
 * returns no content). Music, Trailers and Podcasts therefore read other public YouTube pages.
 */
private val Kiosk.source: KioskSource
    get() = when (this) {
        Kiosk.LIVE -> KioskSource.NewPipeKiosk("live")
        Kiosk.GAMING -> KioskSource.NewPipeKiosk("trending_gaming")
        // "Top 100 Music Videos Global", published by YouTube Music Global Charts and updated weekly.
        Kiosk.MUSIC -> KioskSource.Playlist("https://www.youtube.com/playlist?list=PL4fGSI1pDJn5kI81J1fYWK5eZRl1zJ5kM")
        // Rotten Tomatoes Trailers: new movie and series trailers, several a day.
        Kiosk.TRAILERS -> KioskSource.ChannelVideos("UCi8e0iOVk1fEOogdfu4YgfA")
        // Recent, long podcast episodes from many shows, in the viewer's region; pages like any search.
        Kiosk.PODCASTS -> KioskSource.Search("podcast")
    }

private val SearchFilter.contentFilter
    get() = when (this) {
        SearchFilter.ALL -> YoutubeSearchQueryHandlerFactory.ALL
        SearchFilter.VIDEOS -> YoutubeSearchQueryHandlerFactory.VIDEOS
        SearchFilter.CHANNELS -> YoutubeSearchQueryHandlerFactory.CHANNELS
        SearchFilter.PLAYLISTS -> YoutubeSearchQueryHandlerFactory.PLAYLISTS
    }

private fun String.toTabKind(): ChannelTabKind? = when (this) {
    ChannelTabs.VIDEOS -> ChannelTabKind.VIDEOS
    ChannelTabs.SHORTS -> ChannelTabKind.SHORTS
    ChannelTabs.LIVESTREAMS -> ChannelTabKind.LIVE
    ChannelTabs.PLAYLISTS -> ChannelTabKind.PLAYLISTS
    ChannelTabs.PODCASTS -> ChannelTabKind.PODCASTS
    else -> null
}

/** RSS gives an ISO timestamp as the "textual" date; drop it so the UI formats [VideoSummary.uploadedAtEpochMs]. */
private fun VideoSummary.withoutFeedDateText() = if (uploadedAtEpochMs != null) copy(uploadedText = null) else this
