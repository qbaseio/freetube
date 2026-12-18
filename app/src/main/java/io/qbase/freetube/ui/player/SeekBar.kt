package io.qbase.freetube.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.qbase.freetube.core.model.PlannedSegment

/** YouTube's red, for the played part of the bar and the thumb. */
val PlayedColor = Color(0xFFFF0033)
private val BufferedColor = Color.White.copy(alpha = 0.5f)
private val RemainingColor = Color.White.copy(alpha = 0.25f)

/** Height of the seek bar's touch area; its track runs through the middle. */
val SeekBarTouchHeight = 24.dp

/**
 * Thin YouTube-style seek bar: red played part, grey buffered part, SponsorBlock stripes and a red thumb that grows
 * while dragged. [slider] holds the drag; the caller seeks in [onSeek] when the drag ends.
 */
@Composable
fun SeekBar(
    slider: SliderState,
    bufferedFraction: Float,
    durationMs: Long,
    segments: List<PlannedSegment>,
    enabled: Boolean,
    onSeek: () -> Unit,
    modifier: Modifier = Modifier,
    /** Let the track reach both edges: the Slider insets it by half the thumb's width. */
    edgeToEdge: Boolean = false,
) {
    // The default 48 dp touch target would push the track away from the player's bottom edge.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Slider(
            state = slider,
            onValueChange = { slider.value = it },
            onValueChangeFinished = onSeek,
            enabled = enabled,
            thumb = { state ->
                Box(Modifier.size(SeekBarTouchHeight), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(if (state.isDragging) 18.dp else 12.dp)
                            .background(PlayedColor, CircleShape),
                    )
                }
            },
            track = { state ->
                val height = if (state.isDragging) 5.dp else 3.dp
                ProgressTrack(
                    playedFraction = state.value,
                    bufferedFraction = bufferedFraction,
                    durationMs = durationMs,
                    segments = segments,
                    height = height,
                    modifier = Modifier.fillMaxWidth().height(height),
                )
            },
            modifier = modifier
                .then(if (edgeToEdge) Modifier.widenBy(SeekBarTouchHeight) else Modifier)
                .fillMaxWidth()
                .height(SeekBarTouchHeight),
        )
    }
}

/** Measures the content [extra] wider than the space given and centers it, overhanging both sides equally. */
private fun Modifier.widenBy(extra: Dp) = layout { measurable, constraints ->
    val px = extra.roundToPx()
    val width = constraints.maxWidth + px
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-px / 2, 0) }
}

/** The bar without a thumb, along the player's bottom edge while the controls are hidden. */
@Composable
fun ProgressLine(playedFraction: Float, bufferedFraction: Float, modifier: Modifier = Modifier) {
    ProgressTrack(playedFraction, bufferedFraction, durationMs = 0, segments = emptyList(), height = 2.dp, modifier)
}

@Composable
private fun ProgressTrack(
    playedFraction: Float,
    bufferedFraction: Float,
    durationMs: Long,
    segments: List<PlannedSegment>,
    height: Dp,
    modifier: Modifier,
) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val w = size.width
        val h = size.height
        drawRect(RemainingColor, size = Size(w, h))
        drawRect(BufferedColor, size = Size(w * bufferedFraction.coerceIn(0f, 1f), h))
        drawRect(PlayedColor, size = Size(w * playedFraction.coerceIn(0f, 1f), h))
        if (durationMs > 0) drawSegments(segments, durationMs)
    }
}

/** SponsorBlock segments as colored stripes across the track. */
private fun DrawScope.drawSegments(segments: List<PlannedSegment>, durationMs: Long) {
    segments.forEach { planned ->
        val start = planned.segment.startMs.toFloat() / durationMs * size.width
        val end = planned.segment.endMs.coerceAtMost(durationMs).toFloat() / durationMs * size.width
        drawRect(
            planned.segment.category.color(),
            Offset(start, 0f),
            Size((end - start).coerceAtLeast(2f), size.height),
        )
    }
}
