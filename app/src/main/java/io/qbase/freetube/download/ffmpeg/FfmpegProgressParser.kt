package io.qbase.freetube.download.ffmpeg

/**
 * Parses the key=value lines ffmpeg writes with `-progress pipe:1`. Each report is a block of lines ending
 * with `progress=continue` or `progress=end`; [accept] returns a [FfmpegProgress] when a block ends.
 */
class FfmpegProgressParser(private val expectedDurationMs: Long?) {
    private val block = HashMap<String, String>()

    fun accept(line: String): FfmpegProgress? {
        val eq = line.indexOf('=')
        if (eq <= 0) return null
        val key = line.substring(0, eq).trim()
        val value = line.substring(eq + 1).trim()
        if (key != "progress") {
            block[key] = value
            return null
        }
        val outTimeMs = outTimeMs()
        val speed = block["speed"]?.removeSuffix("x")?.trim()?.toFloatOrNull()
        block.clear()
        val done = value == "end"
        val fraction = when {
            done -> 1f
            expectedDurationMs == null || expectedDurationMs <= 0 -> null
            else -> (outTimeMs.toFloat() / expectedDurationMs).coerceIn(0f, 1f)
        }
        return FfmpegProgress(outTimeMs, fraction, speed, done)
    }

    /** `out_time_us` (microseconds); `out_time_ms` is also microseconds despite its name; `out_time` is HH:MM:SS.micro. */
    private fun outTimeMs(): Long {
        block["out_time_us"]?.toLongOrNull()?.let { return (it / 1000).coerceAtLeast(0) }
        block["out_time_ms"]?.toLongOrNull()?.let { return (it / 1000).coerceAtLeast(0) }
        val parts = block["out_time"]?.split(':') ?: return 0
        if (parts.size != 3) return 0
        val h = parts[0].toLongOrNull() ?: return 0
        val m = parts[1].toLongOrNull() ?: return 0
        val s = parts[2].toDoubleOrNull() ?: return 0
        return ((h * 3600 + m * 60) * 1000 + (s * 1000).toLong()).coerceAtLeast(0)
    }
}
