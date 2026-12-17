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
        if (cursor == null) {
            val extractor = YouTube.kioskList.getExtractorById(kiosk.extractorId, null)
            extractor.fetchPage()
            val info = KioskInfo.getInfo(extractor)
            itemPage(info.relatedItems, info.nextPage) { KioskPage(info.url, it) }
        } else {
            val state = cursor.value as KioskPage
            val page = KioskInfo.getMoreItems(YouTube, state.url, state.page)
            itemPage(page.items, page.nextPage) { KioskPage(state.url, it) }
        }
    }

    suspend fun search(query: String, filter: SearchFilter, cursor: PageCursor?): ItemPage<ListItem> =
        withContext(io) {
            val handler = YouTube.searchQHFactory.fromQuery(query, listOf(filter.contentFilter), "")
            if (cursor == null) {
                val info = SearchInfo.getInfo(YouTube, handler)
                itemPage(info.relatedItems, info.nextPage) { it }
            } else {
                val page = SearchInfo.getMoreItems(YouTube, handler, cursor.value as Page)
                itemPage(page.items, page.nextPage) { it }
            }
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
        val handler = tab.ref.value as ListLinkHandler
        if (cursor == null) {
            val info = ChannelTabInfo.getInfo(YouTube, handler)
            itemPage(info.relatedItems, info.nextPage) { it }
        } else {
            val page = ChannelTabInfo.getMoreItems(YouTube, handler, cursor.value as Page)
            itemPage(page.items, page.nextPage) { it }
        }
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

private val Kiosk.extractorId
    get() = when (this) {
        Kiosk.LIVE -> "live"
        Kiosk.GAMING -> "trending_gaming"
        Kiosk.MUSIC -> "trending_music"
        Kiosk.TRAILERS -> "trending_movies_and_shows"
        Kiosk.PODCASTS -> "trending_podcasts_episodes"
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
