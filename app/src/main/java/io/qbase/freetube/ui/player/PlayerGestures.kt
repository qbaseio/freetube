package io.qbase.freetube.ui.player

import io.qbase.freetube.core.model.Chapter

/** How far one double-tap (or a follow-up tap) seeks. */
const val DOUBLE_TAP_SEEK_MS = 10_000L

/** Speeds offered in the player's settings sheet. */
val PLAYBACK_SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** Where seeking [deltaMs] from [positionMs] lands: never before the start, nor past the end when [durationMs] is known. */
fun seekTarget(positionMs: Long, durationMs: Long, deltaMs: Long): Long {
    val target = (positionMs + deltaMs).coerceAtLeast(0)
    return if (durationMs > 0) target.coerceAtMost(durationMs) else target
}

/** The chapter playing at [positionMs]: the last one that started at or before it; null before the first. */
fun chapterAt(chapters: List<Chapter>, positionMs: Long): Chapter? =
    chapters.lastOrNull { it.startSec * 1000L <= positionMs }

/** "1.25×", "2×", "0.5×". */
fun formatSpeed(speed: Float): String {
    val text = if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString().trimEnd('0')
    return "$text×"
}
