package io.qbase.freetube.core.logging

import java.util.logging.Logger

/**
 * The app's own log (tag `FreeTube`). java.util.logging rather than android.util.Log: Android forwards it to
 * logcat with the logger name as the tag, and it also works in JVM unit tests. Android drops levels below INFO,
 * so use `info` and `warning`. Never put stream URLs in a message (DESIGN.md §15.2); pass messages of foreign
 * exceptions through [redactStreamUrls].
 */
val appLog: Logger = Logger.getLogger("FreeTube")

/** Logcat priorities, lowest first. */
enum class LogLevel(val letter: Char) {
    VERBOSE('V'), DEBUG('D'), INFO('I'), WARN('W'), ERROR('E'), ASSERT('F');

    companion object {
        fun fromLetter(c: Char): LogLevel? = entries.firstOrNull { it.letter == c }
    }
}

/**
 * The logcat command for the app's own log from [minLevel] up (DESIGN.md §15.1): `threadtime` format, the last
 * [backlog] lines the device buffer holds first, then follow. The `*:<letter>` filterspec makes logcat drop lower
 * lines itself, backlog included.
 */
fun logcatArgs(minLevel: LogLevel, backlog: Int): List<String> =
    listOf("logcat", "-v", "threadtime", "-T", backlog.toString(), "*:${minLevel.letter}")

/** One logcat line. [id] is given by [LogCollector], in arrival order; [time] is logcat's `MM-DD HH:MM:SS.mmm`. */
data class LogEntry(
    val time: String,
    val pid: Int,
    val tid: Int,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val id: Long = 0,
) {
    /** `HH:MM:SS.mmm`, for the screen. */
    val clock: String get() = time.substringAfter(' ')
}

// `12-16 11:49:03.123  1234  1260 I FreeTube: message` (logcat -v threadtime). The tag may contain spaces and
// colons; logcat ends it with ": ", and pads short tags with spaces before the colon.
private val THREADTIME = Regex("""^(\d\d-\d\d \d\d:\d\d:\d\d\.\d{3})\s+(\d+)\s+(\d+)\s+([VDIWEF])\s(.*?)\s*: (.*)$""")

/** Parses a `logcat -v threadtime` line; null for lines that aren't log entries (`--------- beginning of main`). */
fun parseLogcatLine(line: String): LogEntry? {
    val m = THREADTIME.matchEntire(line.trimEnd('\r')) ?: return null
    val (time, pid, tid, level, tag, message) = m.destructured
    return LogEntry(
        time = time,
        pid = pid.toIntOrNull() ?: return null,
        tid = tid.toIntOrNull() ?: return null,
        level = LogLevel.fromLetter(level[0]) ?: return null,
        tag = tag,
        message = message,
    )
}

/** The entries at [minLevel] or above whose tag or message contains [query] (ignoring case; blank matches all). */
fun filterLogs(entries: List<LogEntry>, minLevel: LogLevel, query: String): List<LogEntry> {
    val q = query.trim()
    if (minLevel == LogLevel.VERBOSE && q.isEmpty()) return entries
    return entries.filter { e ->
        e.level >= minLevel && (q.isEmpty() || e.tag.contains(q, ignoreCase = true) || e.message.contains(q, ignoreCase = true))
    }
}

// Stream and caption URLs are signed and expire, and stream URLs carry the device's IP address: they must not be
// persisted (DESIGN.md §15.4, §16).
private val STREAM_URL =
    Regex("""(https?://(?:[A-Za-z0-9.-]*googlevideo\.com|(?:www\.)?youtube\.com/api/timedtext))[^\s"'<>)\]}]*""")

/** Replaces the path and query of every `*.googlevideo.com` URL, and the query of caption URLs, with `/…`. */
fun redactStreamUrls(text: String): String = STREAM_URL.replace(text) { "${it.groupValues[1]}/…" }

/** One entry as an export line, in logcat's own format. */
fun formatLogEntry(e: LogEntry): String =
    "${e.time} ${e.pid.toString().padStart(5)} ${e.tid.toString().padStart(5)} ${e.level.letter} ${e.tag}: ${e.message}"

/** The text of a shared log file: [header] lines, a blank line, then the entries, with stream URLs redacted. */
fun formatLogExport(header: List<String>, entries: List<LogEntry>): String = buildString {
    header.forEach { appendLine(it) }
    appendLine()
    entries.forEach { appendLine(redactStreamUrls(formatLogEntry(it))) }
}

/**
 * Most characters a copy may hold. Clip data crosses Binder, whose transaction limit is about 1 MB; at two bytes
 * a character this keeps well below it. Larger selections go through Share instead.
 */
const val MAX_COPY_CHARS = 200_000

/** The text copied for [entries]: one line each, in logcat's format, with stream URLs redacted. */
fun formatLogCopy(entries: List<LogEntry>): String = entries.joinToString("\n") { redactStreamUrls(formatLogEntry(it)) }
