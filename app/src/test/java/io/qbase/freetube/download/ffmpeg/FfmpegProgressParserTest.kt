package io.qbase.freetube.download.ffmpeg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FfmpegProgressParserTest {
    private fun FfmpegProgressParser.feed(text: String) = text.trimIndent().lines().mapNotNull { accept(it) }

    @Test
    fun `reports one progress per block`() {
        val reports = FfmpegProgressParser(expectedDurationMs = 10_000).feed(
            """
            frame=0
            out_time_us=2500000
            out_time_ms=2500000
            out_time=00:00:02.500000
            speed=31.4x
            progress=continue
            out_time_us=10000000
            speed=30x
            progress=end
            """,
        )
        assertEquals(
            listOf(FfmpegProgress(2_500, 0.25f, 31.4f, false), FfmpegProgress(10_000, 1f, 30f, true)),
            reports,
        )
    }

    @Test
    fun `unknown duration gives no fraction until the end`() {
        val reports = FfmpegProgressParser(expectedDurationMs = null).feed(
            """
            out_time_us=1000000
            progress=continue
            progress=end
            """,
        )
        assertNull(reports[0].fraction)
        assertEquals(1f, reports[1].fraction)
    }

    @Test
    fun `falls back to out_time and handles N A values`() {
        val reports = FfmpegProgressParser(expectedDurationMs = 7_384_000).feed(
            """
            out_time_us=N/A
            out_time=02:03:04.500000
            speed=N/A
            progress=continue
            """,
        )
        assertEquals(7_384_500L, reports.single().outTimeMs)
        assertEquals(1f, reports.single().fraction)
        assertNull(reports.single().speed)
    }

    @Test
    fun `negative times at the start clamp to zero`() {
        val report = FfmpegProgressParser(expectedDurationMs = 1_000).feed("out_time_us=-23219\nprogress=continue").single()
        assertEquals(0L, report.outTimeMs)
        assertEquals(0f, report.fraction)
    }

    @Test
    fun `ignores lines that are not key value pairs`() {
        assertEquals(emptyList<FfmpegProgress>(), FfmpegProgressParser(1_000).feed("garbage\n=x\n"))
    }
}
