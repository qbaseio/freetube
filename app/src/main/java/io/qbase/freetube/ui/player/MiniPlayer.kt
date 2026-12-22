// Media3's Compose state holders (ContentFrame, button and progress states) are still @UnstableApi.
@file:OptIn(UnstableApi::class)

package io.qbase.freetube.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import io.qbase.freetube.R
import io.qbase.freetube.ui.components.VideoThumbnail

/** Compact player above the bottom navigation while something plays and its page isn't shown. */
@Composable
fun MiniPlayer(
    player: Player,
    onOpen: (videoId: String) -> Unit,
    onOpenQueue: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = rememberCurrentMediaItemState(player).mediaItem ?: return
    val metadata = item.mediaMetadata
    val playPause = rememberPlayPauseButtonState(player)
    val progress = rememberProgressStateWithTickInterval(player, 1_000L)

    Surface(tonalElevation = 3.dp, modifier = modifier.fillMaxWidth()) {
        Column {
            // A restored item isn't prepared yet: its duration is only in the metadata.
            val duration = progress.durationMs.takeIf { it > 0 } ?: metadata.durationMs ?: 0
            LinearProgressIndicator(
                progress = { if (duration > 0) (progress.currentPositionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                drawStopIndicator = {},
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(item.mediaId) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VideoThumbnail(metadata.artworkUri?.toString(), Modifier.width(96.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        metadata.title?.toString().orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        metadata.artist?.toString().orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = playPause::onClick, enabled = playPause.isEnabled) {
                    Icon(
                        painterResource(if (playPause.showPlay) R.drawable.ic_play_arrow else R.drawable.ic_pause),
                        contentDescription = stringResource(if (playPause.showPlay) R.string.player_play else R.string.player_pause),
                    )
                }
                IconButton(onClick = onOpenQueue) {
                    Icon(painterResource(R.drawable.ic_queue_music), contentDescription = stringResource(R.string.queue_open))
                }
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.player_close))
                }
            }
        }
    }
}

