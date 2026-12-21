// Media3's Compose button states are still @UnstableApi.
@file:OptIn(UnstableApi::class)

package io.qbase.freetube.ui.player

import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberNextButtonState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberPreviousButtonState
import io.qbase.freetube.R
import io.qbase.freetube.core.model.Chapter
import io.qbase.freetube.player.SleepTimer
import io.qbase.freetube.ui.format.formatDuration

private val ButtonBackground = Color.Black.copy(alpha = 0.35f)

/**
 * The overlay shown while the controls are visible, laid out like YouTube's: collapse, sleep-timer chip, autoplay
 * and settings on top; previous, play/pause and next in the middle; time, chapter and full screen at the bottom.
 * The seek bar is drawn by [VideoPlayer], which also keeps it while the controls are hidden.
 */
@Composable
internal fun Controls(
    player: Player,
    observation: PlayerObservation,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onCollapse: () -> Unit,
    sleepTimer: SleepTimer,
    autoplay: Boolean?,
    onSetAutoplay: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    positionMs: Long,
    durationMs: Long,
    chapters: List<Chapter>,
    /** Space kept free under the bottom row for the seek bar. */
    bottomInset: Dp,
    /** Whether captions show; null hides the CC button (the item has no caption tracks). */
    captionsOn: Boolean? = null,
    onToggleCaptions: () -> Unit = {},
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))) {
        TopBar(isFullscreen, onCollapse, sleepTimer, autoplay, onSetAutoplay, onOpenSettings, captionsOn, onToggleCaptions)
        CenterButtons(player, observation, onPrevious, onNext)
        BottomRow(isFullscreen, onToggleFullscreen, positionMs, durationMs, chapters, bottomInset)
    }
}

@Composable
private fun BoxScope.TopBar(
    isFullscreen: Boolean,
    onCollapse: () -> Unit,
    sleepTimer: SleepTimer,
    autoplay: Boolean?,
    onSetAutoplay: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    captionsOn: Boolean?,
    onToggleCaptions: () -> Unit,
) {
    Row(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onCollapse) {
            Icon(
                painterResource(R.drawable.ic_keyboard_arrow_down),
                contentDescription = stringResource(
                    if (isFullscreen) R.string.player_exit_fullscreen else R.string.player_collapse,
                ),
                tint = Color.White,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        rememberSleepTimerLabel(sleepTimer)?.let { label ->
            Row(
                Modifier
                    .background(ButtonBackground, RoundedCornerShape(50))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_bedtime),
                    contentDescription = stringResource(R.string.sleep_timer),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (autoplay != null) AutoplaySwitch(autoplay, onSetAutoplay)
        if (captionsOn != null) {
            // As in YouTube: filled while captions show, outlined while they're off.
            IconButton(onClick = onToggleCaptions) {
                Icon(
                    painterResource(if (captionsOn) R.drawable.ic_closed_caption else R.drawable.ic_closed_caption_off),
                    contentDescription = stringResource(
                        if (captionsOn) R.string.player_captions_turn_off else R.string.player_captions_turn_on,
                    ),
                    tint = Color.White,
                )
            }
        }
        IconButton(onClick = onOpenSettings) {
            Icon(
                painterResource(R.drawable.ic_settings),
                contentDescription = stringResource(R.string.player_settings),
                tint = Color.White,
            )
        }
    }
}

/** YouTube's pill switch: a play icon in the thumb while on, pause while off. */
@Composable
private fun AutoplaySwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val description = stringResource(if (checked) R.string.player_autoplay_on else R.string.player_autoplay_off)
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        thumbContent = {
            Icon(
                painterResource(if (checked) R.drawable.ic_play_arrow else R.drawable.ic_pause),
                contentDescription = description,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = Color.White.copy(alpha = 0.5f),
            checkedIconColor = Color.Black,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White.copy(alpha = 0.85f),
            uncheckedTrackColor = Color.Black.copy(alpha = 0.3f),
            uncheckedIconColor = Color.Black,
            uncheckedBorderColor = Color.White.copy(alpha = 0.6f),
        ),
        modifier = Modifier.scale(0.75f),
    )
}

@Composable
private fun BoxScope.CenterButtons(
    player: Player,
    observation: PlayerObservation,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val previous = rememberPreviousButtonState(player)
    val next = rememberNextButtonState(player)
    val playPause = rememberPlayPauseButtonState(player)
    val buffering = observation.playbackState == Player.STATE_BUFFERING
    Row(
        Modifier.align(Alignment.Center),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        RoundButton(R.drawable.ic_skip_previous, stringResource(R.string.player_previous), 48.dp, previous.isEnabled, onPrevious)
        if (buffering) {
            // The spinner drawn by VideoPlayer takes the play button's place.
            Spacer(Modifier.size(64.dp))
        } else {
            val ended = observation.playbackState == Player.STATE_ENDED
            RoundButton(
                when {
                    ended -> R.drawable.ic_replay
                    playPause.showPlay -> R.drawable.ic_play_arrow
                    else -> R.drawable.ic_pause
                },
                stringResource(
                    when {
                        ended -> R.string.player_replay
                        playPause.showPlay -> R.string.player_play
                        else -> R.string.player_pause
                    },
                ),
                64.dp,
                playPause.isEnabled,
                playPause::onClick,
            )
        }
        RoundButton(R.drawable.ic_skip_next, stringResource(R.string.player_next), 48.dp, next.isEnabled, onNext)
    }
}

@Composable
private fun RoundButton(@DrawableRes icon: Int, description: String, size: Dp, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(size).background(ButtonBackground, CircleShape).alpha(if (enabled) 1f else 0.4f),
    ) {
        Icon(painterResource(icon), contentDescription = description, tint = Color.White, modifier = Modifier.size(size * 0.6f))
    }
}

@Composable
private fun BoxScope.BottomRow(
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    positionMs: Long,
    durationMs: Long,
    chapters: List<Chapter>,
    bottomInset: Dp,
) {
    Row(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp, end = 4.dp, bottom = bottomInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f)) {
            Text(
                "${formatDuration(positionMs / 1000)} / ${formatDuration(durationMs / 1000)}",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
            )
            chapterAt(chapters, positionMs)?.let { chapter ->
                Text(
                    " · ${chapter.title}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onToggleFullscreen) {
            Icon(
                painterResource(if (isFullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen),
                contentDescription = stringResource(
                    if (isFullscreen) R.string.player_exit_fullscreen else R.string.player_fullscreen,
                ),
                tint = Color.White,
            )
        }
    }
}
