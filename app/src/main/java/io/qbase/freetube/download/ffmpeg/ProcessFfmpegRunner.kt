package io.qbase.freetube.download.ffmpeg

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Runs the ffmpeg executable shipped as `jniLibs/<abi>/libffmpeg.so` in its own process (DESIGN.md §6.3).
 * A crash in ffmpeg can't take the app down, and cancelling kills the process.
 *
 * @param binary the executable; in the app, `nativeLibraryDir/libffmpeg.so`.
 */
class ProcessFfmpegRunner(
    private val binary: File,
    private val io: CoroutineDispatcher,
) : FfmpegRunner {

    override fun run(args: List<String>, expectedDurationMs: Long?): Flow<FfmpegProgress> = channelFlow {
        val process = try {
            ProcessBuilder(command(args)).start()
        } catch (e: IOException) {
            throw FfmpegException(-1, "cannot start ${binary.path}: ${e.message}")
        }
        process.outputStream.close()

        // Blocking pipe reads don't notice cancellation; killing the process closes the pipes and ends them.
        val killOnCancel = launch {
            try {
                awaitCancellation()
            } finally {
                process.stop()
            }
        }
        // Drain stderr in parallel so ffmpeg never blocks on a full pipe; keep the end for error reports.
        // Best effort: a read error (Android closes the pipes when the process is killed) only ends the log.
        val stderr = async {
            val tail = ArrayDeque<String>()
            try {
                process.errorStream.bufferedReader().useLines { lines ->
                    lines.forEach {
                        tail.addLast(it)
                        if (tail.size > STDERR_LINES) tail.removeFirst()
                    }
                }
            } catch (_: IOException) {
            }
            tail.joinToString("\n")
        }

        val parser = FfmpegProgressParser(expectedDurationMs)
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) parser.accept(line)?.let { send(it) }
            }
        } catch (e: IOException) {
            ensureActive() // cancelled: the kill closed the pipe, so report the cancellation, not the read error
            throw FfmpegException(-1, "lost ffmpeg output: ${e.message}")
        }
        val exitCode = process.waitFor()
        val tail = stderr.await()
        killOnCancel.cancel()
        // A kill on cancellation can also end the output cleanly (EOF), then show up as a non-zero exit.
        ensureActive()
        if (exitCode != 0) throw FfmpegException(exitCode, tail)
    }.flowOn(io)

    private fun command(args: List<String>) = buildList {
        add(binary.path)
        // No prompts, no console stats, warnings and errors only on stderr, progress reports on stdout.
        addAll(listOf("-hide_banner", "-nostdin", "-nostats", "-loglevel", "warning", "-progress", "pipe:1"))
        addAll(args)
    }

    private fun Process.stop() {
        if (!isAlive) return
        destroy()
        if (!waitFor(STOP_GRACE_SECONDS, TimeUnit.SECONDS)) destroyForcibly()
    }

    private companion object {
        const val STDERR_LINES = 40
        const val STOP_GRACE_SECONDS = 2L
    }
}
