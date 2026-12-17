package io.qbase.freetube.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import io.qbase.freetube.R
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.player.MediaItems
import io.qbase.freetube.ui.components.VideoRow

/** Compose mirror of the player's playlist, which is the queue (DESIGN.md §7.4). */
@Stable
class QueueState(player: Player) {
    var videos by mutableStateOf(read(player))
        private set
    var currentIndex by mutableIntStateOf(player.currentMediaItemIndex)
        private set

    fun update(player: Player) {
        videos = read(player)
        currentIndex = player.currentMediaItemIndex
    }

    private fun read(player: Player): List<VideoSummary> =
        (0 until player.mediaItemCount).map { MediaItems.toVideo(player.getMediaItemAt(it)) }
}

@Composable
fun rememberQueueState(player: Player): QueueState {
    val state = remember(player) { QueueState(player) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) state.update(player)
            }
        }
        player.addListener(listener)
        state.update(player)
        onDispose { player.removeListener(listener) }
    }
    return state
}

/** The queue: tap to play an entry, × to remove it. [onOpenVideo] opens the playing video's page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(player: Player, onOpenVideo: (String) -> Unit, onDismiss: () -> Unit) {
    val queue = rememberQueueState(player)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.queue_title) + " · " +
                    pluralStringResource(R.plurals.queue_count, queue.videos.size, queue.videos.size),
                style = MaterialTheme.typography.titleMedium,
            )
            TextButton(onClick = {
                player.stop()
                player.clearMediaItems()
                onDismiss()
            }) { Text(stringResource(R.string.queue_clear)) }
        }
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = queue.currentIndex.coerceAtLeast(0))
        LazyColumn(state = listState) {
            itemsIndexed(queue.videos, key = { index, video -> "$index-${video.id}" }) { index, video ->
                val current = index == queue.currentIndex
                VideoRow(
                    video = video,
                    onClick = {
                        if (current) {
                            if (MediaItems.isVideoId(video.id)) onOpenVideo(video.id) // a file without a video id has no page
                            onDismiss()
                        } else {
                            player.seekTo(index, 0)
                            player.prepare()
                            player.play()
                        }
                    },
                    modifier = if (current) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier,
                    trailing = {
                        if (!current) {
                            IconButton(onClick = { player.removeMediaItem(index) }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.queue_remove))
                            }
                        }
                    },
                )
            }
        }
    }
}
