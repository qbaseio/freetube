package io.qbase.freetube.core.model

import java.io.Serializable

/** One entry of a browse list: search results, channel tabs, kiosks. */
sealed interface ListItem {
    /** Stable identity, also used as the lazy-list key. */
    val url: String

    data class Video(val video: VideoSummary, override val url: String) : ListItem
    data class Channel(val channel: ChannelSummary) : ListItem { override val url get() = channel.url }
    data class Playlist(val playlist: PlaylistSummary) : ListItem { override val url get() = playlist.url }
}

data class ChannelSummary(
    val url: String,
    val name: String,
    val avatarUrl: String?,
    val subscriberCount: Long?,
    val videoCount: Long?,
    val description: String?,
    val isVerified: Boolean,
)

data class PlaylistSummary(
    val url: String,
    val name: String,
    val thumbnailUrl: String?,
    val uploaderName: String?,
    val videoCount: Long?,
)

data class ChannelDetail(
    val url: String,
    val name: String,
    val avatarUrl: String?,
    val bannerUrl: String?,
    val subscriberCount: Long?,
    val description: String?,
    val isVerified: Boolean,
    val tabs: List<ChannelTab>,
)

/** A tab of a channel page. [ref] is opaque and only meaningful to the data layer. */
data class ChannelTab(val kind: ChannelTabKind, val ref: OpaqueRef)

enum class ChannelTabKind { VIDEOS, SHORTS, LIVE, PLAYLISTS, PODCASTS }

data class PlaylistDetail(
    val url: String,
    val name: String,
    val thumbnailUrl: String?,
    val uploaderName: String?,
    val uploaderUrl: String?,
    val videoCount: Long?,
    val description: RichText,
    val firstPage: ItemPage<ListItem>,
)

/** The YouTube browse lists the app offers on Home. */
enum class Kiosk { LIVE, GAMING, MUSIC, TRAILERS, PODCASTS }

enum class SearchFilter { ALL, VIDEOS, CHANNELS, PLAYLISTS }

/** One page of a paged list, with the cursor of the next page (null on the last page). */
data class ItemPage<T>(val items: List<T>, val next: PageCursor?)

/**
 * Opaque continuation token. The data layer stores its own page object in it;
 * the UI and ViewModels only pass it back.
 */
class PageCursor(internal val value: Serializable)

/** Opaque handle to a data-layer object, e.g. the link handler of a channel tab. */
class OpaqueRef(internal val value: Serializable)

/** What a YouTube link (opened or shared to the app) points at. */
sealed interface LinkTarget {
    data class Video(val id: String) : LinkTarget
    data class Channel(val url: String) : LinkTarget
    data class Playlist(val url: String) : LinkTarget
}
