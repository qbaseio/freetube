package io.qbase.freetube.core.logging

import io.qbase.freetube.core.util.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

/** Raw log lines from [minLevel] up, until the collector stops collecting. Seam for tests (DESIGN.md §15.1). */
fun interface LogSource {
    fun lines(minLevel: LogLevel): Flow<String>
}

/**
 * The app's own logcat. logd returns an app's own UID's lines without `READ_LOGS`, also those of an earlier
 * process of the app (a crash before a restart). `-T` first prints the most recent [BACKLOG] lines the device
 * buffer still holds, then follows. Logcat itself drops lines below the level it is given.
 */
class LogcatSource @Inject constructor(
    @param:IoDispatcher private val io: CoroutineDispatcher,
) : LogSource {

    override fun lines(minLevel: LogLevel): Flow<String> = channelFlow {
        val process = ProcessBuilder(logcatArgs(minLevel, BACKLOG))
            .redirectErrorStream(true)
            .start()
        process.outputStream.close()
        // Blocking pipe reads don't notice cancellation; killing the process closes the pipe and ends them.
        val killOnCancel = launch {
            try {
                awaitCancellation()
            } finally {
                process.destroy()
            }
        }
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) send(line)
            }
        } catch (e: IOException) {
            ensureActive() // cancelled: Android closes the pipe on kill, so this is the stop, not an error
            throw e
        }
        killOnCancel.cancel()
        process.destroy()
    }.flowOn(io)

    companion object {
        const val BACKLOG = LogCollector.CAPACITY
    }
}
