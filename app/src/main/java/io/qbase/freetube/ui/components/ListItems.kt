package io.qbase.freetube.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.qbase.freetube.R
import io.qbase.freetube.core.model.ChannelSummary
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.PlaylistSummary
import io.qbase.freetube.core.model.VideoSummary

/** Navigation and library callbacks shared by every browse screen. */
data class BrowseActions(
    val openVideo: (videoId: String) -> Unit,
    val openChannel: (url: String) -> Unit,
    val openPlaylist: (url: String) -> Unit,
    /** The ⋮ menu of a video: play next, add to queue, save to playlist. */
    val openVideoMenu: (VideoSummary) -> Unit = {},
    val saveToPlaylist: (VideoSummary) -> Unit = {},
    /**
     * Opens a video's page in place of the current video page (a playlist moving on, DESIGN.md §7.4), with the
     * playlist panel shown if [showPlaylist].
     */
    val replaceVideo: (videoId: String, showPlaylist: Boolean) -> Unit = { id, _ -> openVideo(id) },
    /** Opens the page of a video started from a playlist page, with the playlist panel open, as in YouTube. */
    val openPlaylistVideo: (videoId: String) -> Unit = openVideo,
)

/** Compact row for any [ListItem]. */
@Composable
fun ListItemRow(item: ListItem, actions: BrowseActions, modifier: Modifier = Modifier) {
    when (item) {
        is ListItem.Video -> VideoRow(
            item.video,
            onClick = { actions.openVideo(item.video.id) },
            modifier,
            onMenu = { actions.openVideoMenu(item.video) },
        )
        is ListItem.Channel -> ChannelRow(item.channel, onClick = { actions.openChannel(item.channel.url) }, modifier)
        is ListItem.Playlist -> PlaylistRow(item.playlist, onClick = { actions.openPlaylist(item.playlist.url) }, modifier)
    }
}

/**
 * Full-width card in the style of YouTube's feed: an edge-to-edge thumbnail, then the title, the
 * "channel · views · time" line and the ⋮ button. Used on Home and in the Subscriptions feed.
 */
@Composable
fun VideoCard(video: VideoSummary, onClick: () -> Unit, modifier: Modifier = Modifier, onMenu: (() -> Unit)? = null) {
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(bottom = 16.dp),
    ) {
        VideoThumbnail(
            url = video.thumbnailUrl,
            durationSec = video.durationSec,
            isLive = video.isLive,
            isShort = video.isShort,
            shape = RectangleShape,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.padding(start = 12.dp, top = 12.dp, end = if (onMenu != null) 0.dp else 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    video.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    listOf(video.channelName, videoStatsLine(video)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onMenu != null) MenuButton(onMenu, Modifier.padding(horizontal = 4.dp))
        }
    }
}

/**
 * Compact video row. [onMenu] adds a ⋮ button; [progress] (0..1) draws how far the user watched;
 * [trailing] replaces the menu button (e.g. a remove button); [nowPlaying] marks the thumbnail as playing.
 */
@Composable
fun VideoRow(
    video: VideoSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onMenu: (() -> Unit)? = null,
    progress: Float? = null,
    trailing: (@Composable () -> Unit)? = null,
    nowPlaying: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    /** Non-null while a list is in selection mode: a check circle shows on the thumbnail and the ⋮ menu hides. */
    selected: Boolean? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (selected == true) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.width(168.dp)) {
            Box {
                VideoThumbnail(
                    url = video.thumbnailUrl,
                    durationSec = video.durationSec,
                    isLive = video.isLive,
                    isShort = video.isShort,
                    modifier = Modifier.fillMaxWidth(),
                    badgeIcon = if (nowPlaying) painterResource(R.drawable.ic_equalizer) else null,
                    badgeIconDescription = if (nowPlaying) stringResource(R.string.playlist_now_playing) else null,
                )
                if (selected != null) SelectionMark(selected, Modifier.align(Alignment.TopStart).padding(6.dp))
            }
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp).height(3.dp),
                    drawStopIndicator = {},
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(video.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SecondaryText(video.channelName)
            SecondaryText(videoStatsLine(video))
        }
        when {
            selected != null -> Unit
            trailing != null -> trailing()
            onMenu != null -> MenuButton(onMenu)
        }
    }
}

/** A filled check circle when [selected], else an empty ring, over a thumbnail. */
@Composable
private fun SelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    val shape = CircleShape
    Box(
        modifier
            .size(24.dp)
            .then(
                if (selected) {
                    Modifier.background(MaterialTheme.colorScheme.primary, shape)
                } else {
                    Modifier.background(Color.Black.copy(alpha = 0.35f), shape).border(2.dp, Color.White, shape)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun MenuButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier.size(32.dp)) {
        Icon(
            painterResource(R.drawable.ic_more_vert),
            contentDescription = stringResource(R.string.video_menu),
            modifier = Modifier.size(20.dp),
        )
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

/** Subscribe / Subscribed toggle (local subscriptions, no account). */
@Composable
fun SubscribeButton(subscribed: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    if (subscribed) {
        OutlinedButton(onClick = onToggle, modifier = modifier) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_subscribed))
        }
    } else {
        Button(onClick = onToggle, modifier = modifier) { Text(stringResource(R.string.action_subscribe)) }
    }
}

/** Gear button in a top bar, opening Settings. */
@Composable
fun SettingsButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings_title))
    }
}
