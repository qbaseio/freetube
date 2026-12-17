package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.ChannelSummary
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.PlaylistSummary
import io.qbase.freetube.core.model.VideoSummary
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** Maps any extractor list entry to a [ListItem]; entries the app can't show (e.g. without an id) map to null. */
internal fun InfoItem.toListItem(): ListItem? = when (this) {
    is StreamInfoItem -> toVideoSummary()?.let { ListItem.Video(it, url) }
    is ChannelInfoItem -> ListItem.Channel(
        ChannelSummary(
            url = url,
            name = name,
            avatarUrl = thumbnails.bestUrl(maxWidth = 176),
            subscriberCount = subscriberCount.takeIf { it >= 0 },
            videoCount = streamCount.takeIf { it >= 0 },
            description = description?.takeIf { it.isNotBlank() },
            isVerified = isVerified,
        ),
    )
    is PlaylistInfoItem -> ListItem.Playlist(
        PlaylistSummary(
            url = url,
            name = name,
            thumbnailUrl = thumbnails.bestUrl(maxWidth = 720),
            uploaderName = uploaderName?.takeIf { it.isNotBlank() },
            videoCount = streamCount.takeIf { it >= 0 },
        ),
    )
    else -> null
}

internal fun StreamInfoItem.toVideoSummary(): VideoSummary? {
    val id = YoutubeLinks.parseVideoId(url) ?: return null
    return VideoSummary(
        id = id,
        title = name,
        channelName = uploaderName.orEmpty(),
        channelUrl = uploaderUrl,
        thumbnailUrl = thumbnails.bestUrl(maxWidth = 720),
        durationSec = duration.takeIf { it > 0 },
        viewCount = viewCount.takeIf { it >= 0 },
        uploadedText = textualUploadDate?.takeIf { it.isNotBlank() },
        uploadedAtEpochMs = uploadDate?.instant?.toEpochMilli(),
        isLive = streamType.isLive(),
        // RSS feed items don't set the flag; their URL still says /shorts/.
        isShort = isShortFormContent || url.contains("/shorts/"),
    )
}

/** Largest image no wider than [maxWidth]; falls back to the smallest known, then to any image. */
internal fun List<Image>.bestUrl(maxWidth: Int = Int.MAX_VALUE): String? {
    val known = filter { it.width > 0 }
    return (known.filter { it.width <= maxWidth }.maxByOrNull { it.width }
        ?: known.minByOrNull { it.width }
        ?: firstOrNull())?.url
}
