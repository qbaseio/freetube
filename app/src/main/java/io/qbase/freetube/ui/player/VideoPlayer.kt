// Media3's Compose state holders (ContentFrame, button and progress states) are still @UnstableApi.
@file:OptIn(UnstableApi::class)

package io.qbase.freetube.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.res.pluralStringResource
import io.qbase.freetube.player.PlaybackErrors
import io.qbase.freetube.player.SleepTimer
import io.qbase.freetube.core.model.PlannedSegment
import io.qbase.freetube.core.model.SegmentAction
import androidx.compose.foundation.Canvas
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.qbase.freetube.ui.components.message
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackException
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import io.qbase.freetube.R
import io.qbase.freetube.ui.format.formatDuration
import kotlinx.coroutines.delay

private const val CONTROLS_TIMEOUT_MS = 3_000L

/**
 * Video surface with tap-to-show controls: play/pause, seek bar, quality and full screen.
 * [player] is the app's MediaController; the surface attaches to the service's ExoPlayer through it.
 */
@Composable
fun VideoPlayer(
    player: Player,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    sleepTimer: SleepTimer = SleepTimer.Off,
    /** Minutes, [SleepTimer.END_OF_VIDEO] or 0 (off); null hides the sleep timer button. */
    onSetSleepTimer: ((Int) -> Unit)? = null,
    /** In picture-in-picture only the video shows; the system draws the controls. */
    isInPip: Boolean = false,
    /** SponsorBlock segments of the playing video: marked on the seek bar; SHOW_BUTTON ones get a skip button. */
    segments: List<PlannedSegment> = emptyList(),
) {
    val observation = rememberPlayerObservation(player)
    var controlsVisible by rememberSaveable { mutableStateOf(true) }

    // Hide controls a few seconds after the last interaction, while playing.
    LaunchedEffect(controlsVisible, observation.isPlaying) {
        if (controlsVisible && observation.isPlaying) {
            delay(CONTROLS_TIMEOUT_MS)
            controlsVisible = false
        }
    }

    Box(
        modifier
            .background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                controlsVisible = !controlsVisible
            },
        contentAlignment = Alignment.Center,
    ) {
        ContentFrame(player = player, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)

        val error = observation.error
        if (isInPip) return@Box
        when {
            error != null -> PlayerError(error, onRetry = { player.prepare(); player.play() })
            observation.playbackState == Player.STATE_BUFFERING -> CircularProgressIndicator(color = Color.White)
        }

        AnimatedVisibility(
            visible = controlsVisible && error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Controls(player, observation, isFullscreen, onToggleFullscreen, sleepTimer, onSetSleepTimer, segments)
        }

        if (error == null) {
            SkipSegmentButton(
                player,
                segments,
                // Above the time/quality row while the controls show.
                Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = if (controlsVisible) 128.dp else 12.dp),
            )
        }
    }
}

@Composable
private fun Controls(
    player: Player,
    observation: PlayerObservation,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    sleepTimer: SleepTimer,
    onSetSleepTimer: ((Int) -> Unit)?,
    segments: List<PlannedSegment>,
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))) {
        val playPause = rememberPlayPauseButtonState(player)
        if (observation.playbackState != Player.STATE_BUFFERING) {
            IconButton(
                onClick = playPause::onClick,
                enabled = playPause.isEnabled,
                modifier = Modifier.align(Alignment.Center).size(64.dp),
            ) {
                val ended = observation.playbackState == Player.STATE_ENDED
                Icon(
                    painterResource(
                        when {
                            ended -> R.drawable.ic_replay
                            playPause.showPlay -> R.drawable.ic_play_arrow
                            else -> R.drawable.ic_pause
                        },
                    ),
                    contentDescription = stringResource(
                        when {
                            ended -> R.string.player_replay
                            playPause.showPlay -> R.string.player_play
                            else -> R.string.player_pause
                        },
                    ),
                    tint = Color.White,
                    modifier = Modifier.size(48.dp),
                )
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp)) {
            val progress = rememberProgressStateWithTickInterval(player, 500L)
            val duration = progress.durationMs.coerceAtLeast(0)
            val slider = remember { SliderState() }
            // Follow playback, except while the user drags the thumb.
            LaunchedEffect(progress.currentPositionMs, duration, slider.isDragging) {
                if (!slider.isDragging) {
                    slider.value =
                        if (duration > 0) (progress.currentPositionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                val shownPosition =
                    if (slider.isDragging) (slider.value * duration).toLong() else progress.currentPositionMs
                Text(
                    "${formatDuration(shownPosition / 1000)} / ${formatDuration(duration / 1000)}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(start = 8.dp),
                )
                Spacer(Modifier.weight(1f))
                onSetSleepTimer?.let { SleepTimerButton(sleepTimer, it) }
                QualityButton(player, observation)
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
            val sliderColors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color(0xFFFF4E45),
                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
            )
            Slider(
                state = slider,
                onValueChange = { slider.value = it },
                onValueChangeFinished = { player.seekTo((slider.value * duration).toLong()) },
                enabled = duration > 0 && player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM),
                colors = sliderColors,
                track = { state ->
                    Box {
                        SliderDefaults.Track(sliderState = state, colors = sliderColors)
                        if (duration > 0 && segments.isNotEmpty()) SegmentMarks(segments, duration, Modifier.matchParentSize())
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            )
        }
    }
}

/** SponsorBlock segments as colored stripes across the seek bar's track. */
@Composable
private fun SegmentMarks(segments: List<PlannedSegment>, durationMs: Long, modifier: Modifier) {
    Canvas(modifier) {
        val stripe = 4.dp.toPx().coerceAtMost(size.height)
        val top = (size.height - stripe) / 2
        segments.forEach { planned ->
            val start = planned.segment.startMs.toFloat() / durationMs * size.width
            val end = planned.segment.endMs.coerceAtMost(durationMs).toFloat() / durationMs * size.width
            drawRect(planned.segment.category.color(), Offset(start, top), Size((end - start).coerceAtLeast(2f), stripe))
        }
    }
}

/** "Skip intro" and the like, while playback is inside a segment whose category is set to show a button. */
@Composable
private fun SkipSegmentButton(player: Player, segments: List<PlannedSegment>, modifier: Modifier) {
    val buttons = segments.filter { it.action == SegmentAction.SHOW_BUTTON }
    if (buttons.isEmpty()) return
    val progress = rememberProgressStateWithTickInterval(player, 250L)
    val current = buttons.firstOrNull { progress.currentPositionMs in it.segment.startMs until it.segment.endMs - 500 }
        ?: return
    FilledTonalButton(onClick = { player.seekTo(current.segment.endMs) }, modifier = modifier) {
        Text(stringResource(R.string.segment_skip, stringResource(current.segment.category.labelRes())))
    }
}

private val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)

/** Bedtime icon (with the time left while a timer runs) and a menu of durations. */
@Composable
private fun SleepTimerButton(timer: SleepTimer, onSet: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) {
        while (timer is SleepTimer.At) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    Box {
        val label = when (timer) {
            SleepTimer.Off -> null
            is SleepTimer.At -> formatDuration(((timer.endsAtEpochMs - now).coerceAtLeast(0) + 999) / 1000)
            SleepTimer.EndOfVideo -> stringResource(R.string.sleep_timer_end_of_video)
        }
        val description = stringResource(R.string.sleep_timer)
        if (label == null) {
            IconButton(onClick = { open = true }) {
                Icon(painterResource(R.drawable.ic_bedtime), contentDescription = description, tint = Color.White)
            }
        } else {
            TextButton(onClick = { open = true }) {
                Icon(painterResource(R.drawable.ic_bedtime), contentDescription = description, tint = Color.White)
                Text(label, color = Color.White, modifier = Modifier.padding(start = 4.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            fun choose(minutes: Int) {
                onSet(minutes)
                open = false
            }
            if (timer != SleepTimer.Off) {
                DropdownMenuItem(text = { Text(stringResource(R.string.sleep_timer_off)) }, onClick = { choose(0) })
            }
            SLEEP_MINUTES.forEach { minutes ->
                DropdownMenuItem(
                    text = { Text(pluralStringResource(R.plurals.sleep_timer_minutes, minutes, minutes)) },
                    onClick = { choose(minutes) },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sleep_timer_end_of_video)) },
                onClick = { choose(SleepTimer.END_OF_VIDEO) },
                trailingIcon = { if (timer == SleepTimer.EndOfVideo) Text("✓") },
            )
        }
    }
}

@Composable
private fun QualityButton(player: Player, observation: PlayerObservation) {
    val options = remember(observation.tracks) { observation.tracks.videoQualities() }
    if (options.isEmpty()) return
    val fixed = observation.trackParameters.fixedQuality(options)
    var open by remember { mutableStateOf(false) }

    Box {
        val playing = options.firstOrNull { it.height == observation.videoHeight }?.label
            ?: observation.videoHeight.takeIf { it > 0 }?.let { "${it}p" }
        TextButton(onClick = { open = true }) {
            Text(
                fixed?.label ?: playing?.let { stringResource(R.string.player_quality_auto_current, it) }
                    ?: stringResource(R.string.player_quality_auto),
                color = Color.White,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.player_quality_auto)) },
                onClick = { player.selectQuality(null); open = false },
                trailingIcon = { if (fixed == null) Text("✓") },
            )
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = { player.selectQuality(option); open = false },
                    trailingIcon = { if (option == fixed) Text("✓") },
                )
            }
        }
    }
}

@Composable
private fun PlayerError(error: PlaybackException, onRetry: () -> Unit) {
    val network = error.errorCode in PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED..
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
    // A video that couldn't be resolved says why (age-restricted, blocked, removed…), like the video page does.
    val appError = PlaybackErrors.fromCause(error.cause)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(16.dp),
    ) {
        Text(
            appError?.message() ?: stringResource(if (network) R.string.player_error_network else R.string.player_error),
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.action_retry), color = Color.White) }
    }
}
