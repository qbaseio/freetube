package io.qbase.freetube.download.ffmpeg

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Drives [ProcessFfmpegRunner] with a shell script standing in for ffmpeg; the last argument picks its behaviour. */
class ProcessFfmpegRunnerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var fake: File
    private lateinit var argsFile: File
    private lateinit var pidFile: File

    @Before
    fun setUp() {
        assumeTrue("needs /bin/sh", File("/bin/sh").canExecute())
        argsFile = tmp.root.resolve("args")
        pidFile = tmp.root.resolve("pid")
        fake = tmp.newFile("ffmpeg").apply {
            writeText(
                """
                #!/bin/sh
                printf '%s\n' "${'$'}@" > '$argsFile'
                echo ${'$'}${'$'} > '$pidFile'
                for last; do :; done
                case "${'$'}last" in
                  ok)    echo "a warning" >&2
                         printf 'out_time_us=500000\nspeed=2x\nprogress=continue\nout_time_us=1000000\nprogress=end\n'
                         exit 0 ;;
                  fail)  echo "first line" >&2; echo "file:x: Invalid data found when processing input" >&2; exit 183 ;;
                  hang)  printf 'out_time_us=0\nprogress=continue\n'; exec sleep 30 ;;
                  noisy) i=0; while [ ${'$'}i -lt 5000 ]; do echo "log line ${'$'}i ........................................................" >&2; i=${'$'}((i+1)); done
                         echo progress=end; exit 0 ;;
                esac
                """.trimIndent(),
            )
            setExecutable(true)
        }
    }

    private val runner get() = ProcessFfmpegRunner(fake, Dispatchers.IO)

    @Test
    fun `emits progress and completes on success`() = runBlocking {
        val progress = runner.run(listOf("-i", "file:a", "ok"), expectedDurationMs = 1_000).toList()
        assertEquals(listOf(0.5f, 1f), progress.map { it.fraction })
        assertTrue(progress.last().done)
        assertEquals(2f, progress.first().speed)
        // Global options come first, then the command's arguments.
        assertEquals(
            listOf("-hide_banner", "-nostdin", "-nostats", "-loglevel", "warning", "-progress", "pipe:1", "-i", "file:a", "ok"),
            argsFile.readLines(),
        )
    }

    @Test
    fun `non-zero exit throws with the stderr tail`() = runBlocking {
        try {
            runner.run(listOf("fail"), null).toList()
            fail("expected FfmpegException")
        } catch (e: FfmpegException) {
            assertEquals(183, e.exitCode)
            assertEquals("first line\nfile:x: Invalid data found when processing input", e.stderrTail)
            assertTrue(e.message!!.endsWith("Invalid data found when processing input"))
        }
    }

    @Test
    fun `missing binary throws instead of crashing`() = runBlocking {
        try {
            ProcessFfmpegRunner(tmp.root.resolve("nope"), Dispatchers.IO).run(listOf("ok"), null).toList()
            fail("expected FfmpegException")
        } catch (e: FfmpegException) {
            assertEquals(-1, e.exitCode)
        }
    }

    @Test
    fun `cancelling the collector kills the process`() = runBlocking {
        withTimeout(10_000) {
            runner.run(listOf("hang"), 1_000).first()   // first() cancels the flow after one report
        }
        val pid = pidFile.readText().trim()
        assertFalse("process $pid still running", File("/proc/$pid").exists())
    }

    @Test
    fun `heavy stderr output does not block`() = runBlocking {
        withTimeout(20_000) {
            assertTrue(runner.run(listOf("noisy"), null).toList().single().done)
        }
    }
}
