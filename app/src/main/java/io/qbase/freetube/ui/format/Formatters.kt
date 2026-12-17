package io.qbase.freetube.ui.format

import java.util.Locale

/**
 * Compact counts the way YouTube shows them: 999, 1.2K, 12K, 123K, 1.2M, 3.4B.
 * Values are truncated, not rounded (1,299 is "1.2K"), so a count never looks higher than it is.
 */
fun compactCount(value: Long, locale: Locale = Locale.getDefault()): String {
    if (value < 1_000) return value.toString()
    val (divisor, suffix) = when {
        value < 1_000_000 -> 1_000L to "K"
        value < 1_000_000_000 -> 1_000_000L to "M"
        else -> 1_000_000_000L to "B"
    }
    val whole = value / divisor
    if (whole >= 10) return "$whole$suffix"
    val tenth = (value % divisor) * 10 / divisor
    return if (tenth == 0L) "$whole$suffix" else String.format(locale, "%.1f%s", whole + tenth / 10.0, suffix)
}

/** 59 → "0:59", 3_723 → "1:02:03". */
fun formatDuration(totalSec: Long): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Plural quantity for a Long count: Android plurals take an Int. */
fun pluralQuantity(value: Long): Int = value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
