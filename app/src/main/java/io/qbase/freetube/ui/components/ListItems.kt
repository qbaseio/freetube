package io.qbase.freetube.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.qbase.freetube.R
import io.qbase.freetube.core.model.ChannelSummary
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.PlaylistSummary
import io.qbase.freetube.core.model.VideoSummary

/** Navigation callbacks shared by every browse screen. */
data class BrowseActions(
    val openVideo: (videoId: String) -> Unit,
    val openChannel: (url: String) -> Unit,
    val openPlaylist: (url: String) -> Unit,
)

/** Compact row for any [ListItem]. */
@Composable
fun ListItemRow(item: ListItem, actions: BrowseActions, modifier: Modifier = Modifier) {
    when (item) {
        is ListItem.Video -> VideoRow(item.video, onClick = { actions.openVideo(item.video.id) }, modifier)
        is ListItem.Channel -> ChannelRow(item.channel, onClick = { actions.openChannel(item.channel.url) }, modifier)
        is ListItem.Playlist -> PlaylistRow(item.playlist, onClick = { actions.openPlaylist(item.playlist.url) }, modifier)
    }
}

/** Full-width card with a large thumbnail, used on Home. */
@Composable
fun VideoCard(video: VideoSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        VideoThumbnail(
            url = video.thumbnailUrl,
            durationSec = video.durationSec,
            isLive = video.isLive,
            isShort = video.isShort,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.size(8.dp))
        Text(video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOf(video.channelName, videoStatsLine(video)).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun VideoRow(video: VideoSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VideoThumbnail(
            url = video.thumbnailUrl,
            durationSec = video.durationSec,
            isLive = video.isLive,
            isShort = video.isShort,
            modifier = Modifier.width(168.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(video.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SecondaryText(video.channelName)
            SecondaryText(videoStatsLine(video))
        }
    }
}

@Composable
fun ChannelRow(channel: ChannelSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Same width as a video thumbnail so rows of mixed results line up.
        Row(Modifier.width(168.dp), horizontalArrangement = Arrangement.Center) {
            Avatar(channel.avatarUrl, Modifier.size(80.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    channel.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (channel.isVerified) VerifiedBadge()
            }
            channel.subscriberCount?.let { SecondaryText(subscriberCountText(it)) }
            channel.videoCount?.let { SecondaryText(videoCountText(it)) }
        }
    }
}

@Composable
fun PlaylistRow(playlist: PlaylistSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VideoThumbnail(
            url = playlist.thumbnailUrl,
            badgeOverride = playlist.videoCount?.let { videoCountText(it) },
            modifier = Modifier.width(168.dp),
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(painterResource(R.drawable.ic_playlist_play), contentDescription = null, modifier = Modifier.size(16.dp))
                Text(playlist.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            playlist.uploaderName?.let { SecondaryText(it) }
        }
    }
}

@Composable
fun VerifiedBadge(modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_verified),
        contentDescription = stringResource(R.string.verified),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp).size(14.dp),
    )
}

@Composable
private fun SecondaryText(text: String) {
    if (text.isBlank()) return
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
