package io.qbase.freetube.download

import java.util.Locale
import java.util.MissingResourceException

private val CUE_TIMING = Regex("""^(\S+)\s+-->\s+(\S+)""")
private val TAG = Regex("""<[^>]*>""")

/** Cues this short only repeat the previous line in YouTube's auto-generated tracks. */
private const val FLASH_CUE_MS = 50

/**
 * YouTube's auto-generated WebVTT, made readable outside its player (DESIGN.md §16.4). YouTube draws these as
 * roll-up captions: each cue repeats the previous line above the new one, words carry inline timing tags
 * (`<00:00:01.000><c> word</c>`), and 10 ms cues bridge the lines. Other players would show every line twice.
 * This keeps, per cue, only the lines the previous cue didn't show, without tags or cue settings, and drops the
 * bridging cues. People-made tracks don't need it.
 */
fun cleanAutoCaptionVtt(vtt: String): String {
    val blocks = vtt.replace("\r\n", "\n").split(Regex("\n{2,}"))
    val out = StringBuilder()
    var previousLines = emptySet<String>()
    for (block in blocks) {
        val lines = block.lines()
        val timingIndex = lines.indexOfFirst { CUE_TIMING.containsMatchIn(it) }
        if (timingIndex < 0) {
            // The header (WEBVTT, Kind, Language) and any NOTE or STYLE block stay as they are.
            if (out.isEmpty()) out.append(block.trim()).append("\n\n")
            continue
        }
        val timing = CUE_TIMING.find(lines[timingIndex])!!
        val start = timing.groupValues[1]
        val end = timing.groupValues[2]
        val text = lines.drop(timingIndex + 1).map { TAG.replace(it, "").trim() }.filter { it.isNotEmpty() }
        val durationMs = (vttTimeMs(end) ?: 0) - (vttTimeMs(start) ?: 0)
        if (durationMs <= FLASH_CUE_MS || text.isEmpty()) continue
        val fresh = text.filter { it !in previousLines }
        previousLines = text.toSet()
        if (fresh.isEmpty()) continue
        out.append(start).append(" --> ").append(end).append('\n')
        fresh.forEach { out.append(it).append('\n') }
        out.append('\n')
    }
    return out.toString()
}

/** `hh:mm:ss.mmm` or `mm:ss.mmm` in milliseconds; null if it isn't a WebVTT time. */
internal fun vttTimeMs(time: String): Long? {
    val parts = time.split(':')
    if (parts.size !in 2..3) return null
    val seconds = parts.last().replace(',', '.').toDoubleOrNull() ?: return null
    val minutes = parts[parts.size - 2].toLongOrNull() ?: return null
    val hours = if (parts.size == 3) parts[0].toLongOrNull() ?: return null else 0
    return (hours * 3600 + minutes * 60) * 1000 + Math.round(seconds * 1000)
}

/** The ISO 639-2 code MP4 and Matroska store (`eng` for `en-US`); null if Java doesn't know the language. */
fun iso639Language(languageTag: String): String? =
    try {
        Locale.forLanguageTag(languageTag).isO3Language.takeIf { it.length == 3 }
    } catch (_: MissingResourceException) {
        null
    }
