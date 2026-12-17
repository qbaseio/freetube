package io.qbase.freetube.download.ffmpeg

import kotlinx.coroutines.flow.Flow
import java.io.IOException

/** Runs ffmpeg (DESIGN.md §6.3). The only way the app reaches ffmpeg, so the implementation can be swapped. */
interface FfmpegRunner {
    /**
     * Runs ffmpeg with [args] (see [FfmpegCommands]) and emits progress until it exits.
     *
     * The flow completes when ffmpeg exits with status 0 and throws [FfmpegException] otherwise.
     * Cancelling the collector kills the process; the output file is then incomplete and the caller deletes it.
     *
     * @param expectedDurationMs the input's duration, used to compute [FfmpegProgress.fraction]; null if unknown.
     */
    fun run(args: List<String>, expectedDurationMs: Long?): Flow<FfmpegProgress>
}

data class FfmpegProgress(
    /** How far into the output ffmpeg has written. */
    val outTimeMs: Long,
    /** 0..1, or null when the duration is unknown. */
    val fraction: Float?,
    /** Processing speed relative to real time (e.g. 25.0 = 25×), or null if ffmpeg didn't report it. */
    val speed: Float?,
    /** True for ffmpeg's final report. */
    val done: Boolean,
)

/** ffmpeg failed to start or exited with a non-zero status. [stderrTail] holds its last log lines. */
class FfmpegException(val exitCode: Int, val stderrTail: String) :
    IOException("ffmpeg exited with $exitCode: ${stderrTail.lineSequence().lastOrNull { it.isNotBlank() }.orEmpty()}")
