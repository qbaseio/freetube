package io.qbase.freetube.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogLinesTest {

    @Test
    fun logcatFiltersFromTheRecordingLevel() {
        assertEquals(listOf("logcat", "-v", "threadtime", "-T", "5000", "*:W"), logcatArgs(LogLevel.WARN, 5000))
        assertEquals("*:V", logcatArgs(LogLevel.VERBOSE, 1).last())
        assertEquals("*:I", logcatArgs(LogLevel.INFO, 1).last())
        assertEquals("*:F", logcatArgs(LogLevel.ASSERT, 1).last())
    }

    @Test
    fun parsesThreadtimeLine() {
        val e = parseLogcatLine("12-16 11:49:03.123  1234  1260 I FreeTube: Resolved abc: DASH H264 1080p")!!
        assertEquals("12-16 11:49:03.123", e.time)
        assertEquals("11:49:03.123", e.clock)
        assertEquals(1234, e.pid)
        assertEquals(1260, e.tid)
        assertEquals(LogLevel.INFO, e.level)
        assertEquals("FreeTube", e.tag)
        assertEquals("Resolved abc: DASH H264 1080p", e.message)
    }

    @Test
    fun trimsPaddedTagAndKeepsColonsInMessage() {
        val e = parseLogcatLine("12-16 11:49:03.123  1234  1260 E Foo     : bar: baz: 1")!!
        assertEquals("Foo", e.tag)
        assertEquals("bar: baz: 1", e.message)
        assertEquals(LogLevel.ERROR, e.level)
    }

    @Test
    fun keepsTagsWithSpaces() {
        val e = parseLogcatLine("12-16 11:49:03.123  1234  1260 W Some Tag: message")!!
        assertEquals("Some Tag", e.tag)
        assertEquals("message", e.message)
    }

    @Test
    fun parsesEmptyMessageAndFatal() {
        val e = parseLogcatLine("12-16 11:49:03.123  1234  1260 F libc   : ")!!
        assertEquals(LogLevel.ASSERT, e.level)
        assertEquals("libc", e.tag)
        assertEquals("", e.message)
    }

    @Test
    fun dropsBannersAndGarbage() {
        assertNull(parseLogcatLine("--------- beginning of main"))
        assertNull(parseLogcatLine(""))
        assertNull(parseLogcatLine("random text"))
        assertNull(parseLogcatLine("12-16 11:49:03.123  1234  1260 X Tag: unknown level"))
    }

    @Test
    fun stripsCarriageReturn() {
        assertEquals("msg", parseLogcatLine("12-16 11:49:03.123  1  2 D T: msg\r")!!.message)
    }

    private fun entry(level: LogLevel, tag: String, message: String) =
        LogEntry("12-16 00:00:00.000", 1, 1, level, tag, message)

    @Test
    fun filtersByLevelAndQuery() {
        val v = entry(LogLevel.VERBOSE, "A", "noise")
        val d = entry(LogLevel.DEBUG, "EventLogger", "state [READY]")
        val w = entry(LogLevel.WARN, "FreeTube", "Playback error on abc")
        val e = entry(LogLevel.ERROR, "ExoPlayerImpl", "Playback error")
        val all = listOf(v, d, w, e)

        assertEquals(all, filterLogs(all, LogLevel.VERBOSE, ""))
        assertEquals(listOf(d, w, e), filterLogs(all, LogLevel.DEBUG, "  "))
        assertEquals(listOf(w, e), filterLogs(all, LogLevel.WARN, ""))
        assertEquals(listOf(w, e), filterLogs(all, LogLevel.VERBOSE, "PLAYBACK error"))
        assertEquals(listOf(w), filterLogs(all, LogLevel.VERBOSE, "freetube"))
        assertEquals(emptyList<LogEntry>(), filterLogs(all, LogLevel.ERROR, "state"))
    }

    @Test
    fun redactsStreamUrls() {
        val text = "Response code: 403 for https://rr3---sn-abc.googlevideo.com/videoplayback?expire=1&ip=1.2.3.4&sig=x done"
        val redacted = redactStreamUrls(text)
        assertEquals("Response code: 403 for https://rr3---sn-abc.googlevideo.com/… done", redacted)
        assertFalse(redacted.contains("1.2.3.4"))
    }

    @Test
    fun redactsCaptionUrls() {
        val text = "failed: https://www.youtube.com/api/timedtext?v=abc&expire=1&signature=s&fmt=vtt done"
        assertEquals("failed: https://www.youtube.com/api/timedtext/… done", redactStreamUrls(text))
    }

    @Test
    fun leavesOtherUrlsAlone() {
        val text = "Opened https://www.youtube.com/watch?v=abc and (http://r1.googlevideo.com/x?ip=9)"
        assertEquals("Opened https://www.youtube.com/watch?v=abc and (http://r1.googlevideo.com/…)", redactStreamUrls(text))
    }

    @Test
    fun exportsHeaderAndRedactedLines() {
        val e = entry(LogLevel.WARN, "OkHttp", "GET https://r1.googlevideo.com/videoplayback?ip=9.9.9.9")
        val text = formatLogExport(listOf("FreeTube 1.0", "Android 17"), listOf(e))
        val lines = text.lines()
        assertEquals("FreeTube 1.0", lines[0])
        assertEquals("Android 17", lines[1])
        assertEquals("", lines[2])
        assertEquals("12-16 00:00:00.000     1     1 W OkHttp: GET https://r1.googlevideo.com/…", lines[3])
        assertTrue(text.endsWith("\n"))
        assertFalse(text.contains("9.9.9.9"))
    }

    @Test
    fun formattedEntryParsesBack() {
        val e = parseLogcatLine("12-16 11:49:03.123  1234  1260 I FreeTube: hello")!!
        assertEquals(e, parseLogcatLine(formatLogEntry(e)))
    }

    @Test
    fun copiesLinesRedactedWithoutTrailingNewline() {
        val a = entry(LogLevel.INFO, "FreeTube", "Resolved abc")
        val b = entry(LogLevel.ERROR, "OkHttp", "403 https://r1.googlevideo.com/videoplayback?ip=9.9.9.9")
        assertEquals(
            "12-16 00:00:00.000     1     1 I FreeTube: Resolved abc\n" +
                "12-16 00:00:00.000     1     1 E OkHttp: 403 https://r1.googlevideo.com/…",
            formatLogCopy(listOf(a, b)),
        )
        assertEquals("", formatLogCopy(emptyList()))
    }
}
