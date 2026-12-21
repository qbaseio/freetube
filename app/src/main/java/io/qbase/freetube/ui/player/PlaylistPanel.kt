package io.qbase.freetube.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import io.qbase.freetube.R
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.player.MediaItems
import io.qbase.freetube.player.PlaylistContext
import io.qbase.freetube.player.QueueSource
import io.qbase.freetube.player.playlistPosition
import io.qbase.freetube.ui.components.VideoRow
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Compose mirror of the queue when it plays a playlist (DESIGN.md §7.4). [playlist] is null for any other queue. */
@Stable
class PlaylistState(player: Player) {
    var playlist by mutableStateOf<PlaylistContext?>(null)
        private set
    var videos by mutableStateOf<List<VideoSummary>>(emptyList())
        private set
    var currentIndex by mutableIntStateOf(C.INDEX_UNSET)
        private set
    var nextIndex by mutableIntStateOf(C.INDEX_UNSET)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    var shuffle by mutableStateOf(false)
        private set

    init {
        update(player)
    }

    fun update(player: Player) {
        playlist = QueueSource.from(player.playlistMetadata)
        videos = (0 until player.mediaItemCount).map { MediaItems.toVideo(player.getMediaItemAt(it)) }
        currentIndex = player.currentMediaItemIndex
        nextIndex = player.nextMediaItemIndex
        repeatMode = player.repeatMode
        shuffle = player.shuffleModeEnabled
    }

    val position: String get() = playlistPosition(currentIndex, videos.size, playlist?.videoCount)
}

@Composable
fun rememberPlaylistState(player: Player): PlaylistState {
    val state = remember(player) { PlaylistState(player) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_PLAYLIST_METADATA_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    )
                ) {
                    state.update(player)
                }
            }
        }
        player.addListener(listener)
        state.update(player)
        onDispose { player.removeListener(listener) }
    }
    return state
}

/** The collapsed playlist card on the video page: what plays next, and where the queue is in the playlist. */
@Composable
fun PlaylistCard(state: PlaylistState, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val playlist = state.playlist ?: return
    val next = state.videos.getOrNull(state.nextIndex)
    Surface(
        onClick = onExpand,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (next != null) stringResource(R.string.playlist_next_up, next.title) else stringResource(R.string.playlist_last_video),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${playlist.name} · ${state.position}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painterResource(R.drawable.ic_keyboard_arrow_down),
                contentDescription = stringResource(R.string.playlist_open),
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

/**
 * The expanded playlist under the player, as in YouTube: a sheet with a drag handle, a header with the position,
 * repeat and shuffle, then the videos with the current one highlighted and marked as playing. A tapped video plays;
 * the page follows the queue. ×, Back or dragging the header down collapse it.
 */
@Composable
fun PlaylistPanel(
    player: Player,
    state: PlaylistState,
    onCollapse: () -> Unit,
    onVideoMenu: (VideoSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val playlist = state.playlist ?: return
    BackHandler(onBack = onCollapse)
    val scope = rememberCoroutineScope()
    val dragOffset = remember { Animatable(0f) }
    val collapseDistance = with(LocalDensity.current) { COLLAPSE_DRAG.toPx() }
    val drag = Modifier.draggable(
        orientation = Orientation.Vertical,
        state = rememberDraggableState { delta -> scope.launch { dragOffset.snapTo((dragOffset.value + delta).coerceAtLeast(0f)) } },
        onDragStopped = { velocity ->
            if (dragOffset.value > collapseDistance || velocity > FLING_VELOCITY) onCollapse() else dragOffset.animateTo(0f)
        },
    )
    Surface(
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        shadowElevation = 4.dp,
        modifier = modifier.offset { IntOffset(0, dragOffset.value.roundToInt()) },
    ) {
        Column {
            Column(drag) {
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .size(width = 32.dp, height = 4.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .align(Alignment.CenterHorizontally),
                )
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                playlist.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Text(
                                " · ${state.position}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        playlist.uploader?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                    IconButton(onClick = onCollapse) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.playlist_close))
                    }
                }
                Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // The theme's primary is the text color (black or white), so "on" needs more than a tint: a grey
                    // circle behind a full-color icon; "off" is a grey icon.
                    val toggleColors = IconButtonDefaults.iconToggleButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        checkedContentColor = MaterialTheme.colorScheme.onSurface,
                        checkedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    val (repeatIcon, repeatLabel) = when (state.repeatMode) {
                        Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat to R.string.playlist_repeat_all
                        Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one to R.string.playlist_repeat_one
                        else -> R.drawable.ic_repeat to R.string.playlist_repeat_off
                    }
                    IconToggleButton(
                        checked = state.repeatMode != Player.REPEAT_MODE_OFF,
                        onCheckedChange = {
                            player.repeatMode = when (state.repeatMode) {
                                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                else -> Player.REPEAT_MODE_OFF
                            }
                        },
                        colors = toggleColors,
                    ) {
                        Icon(painterResource(repeatIcon), contentDescription = stringResource(repeatLabel))
                    }
                    IconToggleButton(checked = state.shuffle, onCheckedChange = { player.shuffleModeEnabled = it }, colors = toggleColors) {
                        Icon(painterResource(R.drawable.ic_shuffle), contentDescription = stringResource(R.string.playlist_shuffle))
                    }
                }
            }
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.currentIndex.coerceAtLeast(0))
            LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                itemsIndexed(state.videos, key = { index, video -> "$index-${video.id}" }) { index, video ->
                    val current = index == state.currentIndex
                    VideoRow(
                        video = video,
                        onClick = {
                            if (!current) {
                                player.seekTo(index, 0)
                                player.prepare()
                                player.play()
                            }
                        },
                        modifier = if (current) Modifier.background(MaterialTheme.colorScheme.surfaceVariant) else Modifier,
                        onMenu = { onVideoMenu(video) }.takeIf { MediaItems.isVideoId(video.id) },
                        nowPlaying = current,
                    )
                }
            }
        }
    }
}

/** How far the sheet's header must be dragged down to collapse it, or how fast (px/s) it must be flung. */
private val COLLAPSE_DRAG = 96.dp
private const val FLING_VELOCITY = 1500f
