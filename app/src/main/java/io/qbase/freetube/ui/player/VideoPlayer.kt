// Media3's Compose state holders (ContentFrame, progress state) are still @UnstableApi.
@file:OptIn(UnstableApi::class)

package io.qbase.freetube.ui.player

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import io.qbase.freetube.R
import io.qbase.freetube.core.model.Chapter
import io.qbase.freetube.core.model.PlannedSegment
import io.qbase.freetube.core.model.SegmentAction
import io.qbase.freetube.player.CaptionTrackRef
import io.qbase.freetube.player.PlaybackErrors
import io.qbase.freetube.player.captionTracks
import io.qbase.freetube.player.pickCaptionTrack
import io.qbase.freetube.player.selectedCaption
import io.qbase.freetube.player.withCaption
import java.util.Locale
import io.qbase.freetube.player.SleepTimer
import io.qbase.freetube.ui.components.BotCheckButton
import io.qbase.freetube.ui.components.message
import kotlinx.coroutines.delay

private const val CONTROLS_TIMEOUT_MS = 3_000L

private const val CAPTION_TOAST_MS = 2_000L

/** The CC button's confirmation: the track turned on, or null for off. */
private class CaptionToast(val track: CaptionTrackRef?)

/** How long after the last double-tap seek its indicator stays, and further single taps on that side keep seeking. */
private const val SEEK_WINDOW_MS = 700L

/**
 * Video surface with YouTube-style controls: tap to show them, double-tap a side to seek 10 s, a thin seek bar on the
 * bottom edge, a CC button and a gear sheet for quality, speed, captions and the sleep timer.
 * [player] is the app's MediaController; the surface attaches to the service's ExoPlayer through it.
 */
@Composable
fun VideoPlayer(
    player: Player,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    /** The top-left chevron: back on the video page, out of full screen in full screen. */
    onCollapse: () -> Unit = onToggleFullscreen,
    sleepTimer: SleepTimer = SleepTimer.Off,
    /** Minutes, [SleepTimer.END_OF_VIDEO] or 0 (off); null leaves the sleep timer out of the settings sheet. */
    onSetSleepTimer: ((Int) -> Unit)? = null,
    /** The "Autoplay related videos" setting; null hides the switch. */
    autoplay: Boolean? = null,
    onSetAutoplay: (Boolean) -> Unit = {},
    onPrevious: () -> Unit = { player.seekToPrevious() },
    onNext: () -> Unit = { player.seekToNext() },
    /** In picture-in-picture only the video shows; the system draws the controls. */
    isInPip: Boolean = false,
    /** SponsorBlock segments of the playing video: marked on the seek bar; SHOW_BUTTON ones get a skip button. */
    segments: List<PlannedSegment> = emptyList(),
    /** The video's chapters: the current one is named next to the time. */
    chapters: List<Chapter> = emptyList(),
    /** The caption language the user last chose (DESIGN.md §16); null for the device language. */
    captionLanguage: String? = null,
    /** Remembers captions on or off, and the language when it isn't null, for the next videos. */
    onCaptionPreference: (enabled: Boolean, language: String?) -> Unit = { _, _ -> },
) {
    val observation = rememberPlayerObservation(player)
    val captions = remember(observation.tracks) { sortedForMenu(observation.tracks.captionTracks()) }
    val selectedCaption = observation.trackParameters.selectedCaption(captions)
    // "Captions on: English" / "Captions off" for a moment after the CC button, as in YouTube.
    var captionToast by remember { mutableStateOf<CaptionToast?>(null) }
    LaunchedEffect(captionToast) {
        if (captionToast != null) {
            delay(CAPTION_TOAST_MS)
            captionToast = null
        }
    }
    fun showCaption(track: CaptionTrackRef?, rememberLanguage: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.withCaption(track)
        onCaptionPreference(track != null, if (rememberLanguage) track?.choice?.language else null)
    }
    val toggleCaptions = {
        val next = if (selectedCaption != null) {
            null
        } else {
            // The remembered language as the service picks it; failing that, any track: the user asked for captions.
            pickCaptionTrack(captions.map { it.choice }, captionLanguage, Locale.getDefault().toLanguageTag())
                ?.let { picked -> captions.first { it.choice == picked } }
                ?: captions.firstOrNull()
        }
        showCaption(next, rememberLanguage = false)
        captionToast = CaptionToast(next)
    }
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    // Bumped by interactions that should keep the controls up a little longer.
    var interactions by remember { mutableIntStateOf(0) }
    // Double-tap seeking: -1 back, 1 forward, 0 none; taps counts the seeks for the indicator.
    var seekSide by remember { mutableIntStateOf(0) }
    var seekTaps by remember { mutableIntStateOf(0) }

    val progress = rememberProgressStateWithTickInterval(player, 500L)
    val duration = progress.durationMs.coerceAtLeast(0)
    val slider = remember { SliderState() }
    // Follow playback, except while the user drags the thumb.
    LaunchedEffect(progress.currentPositionMs, duration, slider.isDragging) {
        if (!slider.isDragging) {
            slider.value = if (duration > 0) (progress.currentPositionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
        }
    }
    val bufferedFraction = if (duration > 0) (progress.bufferedPositionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f

    // Hide controls a few seconds after the last interaction, while playing.
    LaunchedEffect(controlsVisible, observation.isPlaying, slider.isDragging, interactions) {
        if (controlsVisible && observation.isPlaying && !slider.isDragging) {
            delay(CONTROLS_TIMEOUT_MS)
            controlsVisible = false
        }
    }
    LaunchedEffect(seekSide, seekTaps) {
        if (seekSide != 0) {
            delay(SEEK_WINDOW_MS)
            seekSide = 0
            seekTaps = 0
        }
    }

    fun seekBy(side: Int) {
        val target = seekTarget(player.currentPosition, player.duration, side * DOUBLE_TAP_SEEK_MS)
        player.seekTo(target)
        if (seekSide != side) seekTaps = 0
        seekSide = side
        seekTaps++
        interactions++
    }

    Box(
        modifier
            // While video plays here, the display's timeout must not turn the screen off (the service's
            // wake lock keeps only the CPU and network awake). Paused, ended or off screen: the timeout applies.
            .then(if (observation.isPlaying) Modifier.keepScreenOn() else Modifier)
            .background(Color.Black)
            .pointerInput(player) {
                detectTapGestures(
                    onTap = { offset ->
                        val side = if (offset.x < size.width / 2) -1 else 1
                        // Right after a double-tap seek, more taps on the same side keep seeking, as in YouTube.
                        if (seekSide == side) seekBy(side) else controlsVisible = !controlsVisible
                    },
                    onDoubleTap = { offset -> seekBy(if (offset.x < size.width / 2) -1 else 1) },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        ContentFrame(player = player, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        CaptionOverlay(
            cues = observation.cues,
            liftedBy = when {
                isInPip || !controlsVisible -> 0.dp
                // Above the bottom row and the seek bar.
                isFullscreen -> 16.dp + SeekBarTouchHeight + 48.dp
                else -> 56.dp
            },
            modifier = if (isFullscreen && !isInPip) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier,
        )

        val error = observation.error
        if (isInPip) return@Box
        when {
            error != null -> PlayerError(error, onRetry = { player.prepare(); player.play() })
            observation.playbackState == Player.STATE_BUFFERING -> CircularProgressIndicator(color = Color.White)
        }

        if (seekSide != 0) SeekIndicator(seekSide, seekTaps)
        captionToast?.let { toast ->
            Text(
                toast.track?.let { stringResource(R.string.captions_on_toast, captionLabel(it)) }
                    ?: stringResource(R.string.captions_off_toast),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }

        // Full screen keeps clear of the cutout and the system bars, if they show.
        val chrome = if (isFullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier
        val seekBarBottom = if (isFullscreen) 16.dp else 0.dp
        AnimatedVisibility(
            visible = controlsVisible && error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            val shownPosition = if (slider.isDragging) (slider.value * duration).toLong() else progress.currentPositionMs
            Box(chrome.fillMaxSize()) {
                Controls(
                    player = player,
                    observation = observation,
                    isFullscreen = isFullscreen,
                    onToggleFullscreen = onToggleFullscreen,
                    onCollapse = onCollapse,
                    sleepTimer = sleepTimer,
                    autoplay = autoplay,
                    onSetAutoplay = onSetAutoplay,
                    onOpenSettings = { showSettings = true },
                    onPrevious = onPrevious,
                    onNext = onNext,
                    positionMs = shownPosition,
                    durationMs = duration,
                    chapters = chapters,
                    bottomInset = if (isFullscreen) seekBarBottom + SeekBarTouchHeight else 12.dp,
                    captionsOn = if (captions.isEmpty()) null else selectedCaption != null,
                    onToggleCaptions = {
                        toggleCaptions()
                        interactions++
                    },
                )
            }
        }

        if (error == null) {
            val seekBarModifier = if (isFullscreen) {
                chrome.padding(start = 16.dp, end = 16.dp, bottom = seekBarBottom)
            } else {
                // Inline, the track runs along the player's bottom edge and the thumb straddles it, as in YouTube.
                Modifier.offset(y = SeekBarTouchHeight / 2 - 1.5.dp)
            }
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter).then(seekBarModifier),
            ) {
                SeekBar(
                    slider = slider,
                    bufferedFraction = bufferedFraction,
                    durationMs = duration,
                    segments = segments,
                    enabled = duration > 0 && player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM),
                    onSeek = {
                        player.seekTo((slider.value * duration).toLong())
                        interactions++
                    },
                    edgeToEdge = !isFullscreen,
                )
            }
            if (!controlsVisible && !isFullscreen) {
                ProgressLine(slider.value, bufferedFraction, Modifier.align(Alignment.BottomCenter))
            }

            SkipSegmentButton(
                player,
                segments,
                // Above the bottom row while the controls show.
                Modifier
                    .align(Alignment.BottomEnd)
                    .then(chrome)
                    .padding(end = 12.dp, bottom = if (controlsVisible) seekBarBottom + 64.dp else 12.dp),
            )
        }
    }

    if (showSettings) {
        PlayerSettingsSheet(
            player,
            observation,
            sleepTimer,
            onSetSleepTimer,
            onDismiss = { showSettings = false },
            captions = captions,
            selectedCaption = selectedCaption,
            onSelectCaption = { showCaption(it, rememberLanguage = true) },
        )
    }
}

/** The double-tap seek feedback over the tapped half: arrows and how far it went. */
@Composable
private fun BoxScope.SeekIndicator(side: Int, taps: Int) {
    val seconds = (taps * DOUBLE_TAP_SEEK_MS / 1000).toInt()
    Box(
        Modifier
            .align(if (side < 0) Alignment.CenterStart else Alignment.CenterEnd)
            .fillMaxWidth(0.4f)
            .fillMaxHeight()
            .background(
                Color.White.copy(alpha = 0.15f),
                if (side < 0) RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50)
                else RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painterResource(if (side < 0) R.drawable.ic_fast_rewind else R.drawable.ic_fast_forward),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(32.dp),
            )
            Text(
                pluralStringResource(R.plurals.player_seek_seconds, seconds, seconds),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
            )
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
        BotCheckButton(appError, onSolved = onRetry)
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.action_retry), color = Color.White) }
    }
}
