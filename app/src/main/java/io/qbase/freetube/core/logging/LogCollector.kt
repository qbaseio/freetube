package io.qbase.freetube.core.logging

import io.qbase.freetube.core.util.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the app's recent log lines in memory while logging is on (DESIGN.md §15.1). `FreeTubeApp` calls
 * [start] and [stop] from the `debug.loggingEnabled` setting. Lines are published at most every [batchMs], so
 * a burst of lines doesn't recompose the Logging screen once per line. Nothing is written to disk.
 */
@Singleton
class LogCollector internal constructor(
    private val source: LogSource,
    io: CoroutineDispatcher,
    private val capacity: Int,
    private val batchMs: Long,
) {
    @Inject constructor(source: LogSource, @IoDispatcher io: CoroutineDispatcher) : this(source, io, CAPACITY, BATCH_MS)

    private val scope = CoroutineScope(SupervisorJob() + io)
    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>()
    private var nextId = 0L
    private var dirty = false

    /** Bumped by [stop], so a reader that is still winding down can't add lines to an emptied buffer. */
    private var generation = 0
    private var job: Job? = null

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())

    /** The kept lines, oldest first; at most [CAPACITY]. */
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun start() {
        synchronized(lock) {
            if (job?.isActive == true) return
            val gen = generation
            job = scope.launch {
                val publisher = launch {
                    while (true) {
                        delay(batchMs)
                        publish(gen)
                    }
                }
                try {
                    source.lines().collect { line -> parseLogcatLine(line)?.let { add(it, gen) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    add(note(LogLevel.ERROR, "Can't read the app's log: $e"), gen)
                }
                publisher.cancel()
                publish(gen)
            }
        }
    }

    /** Stops reading and forgets every line. */
    fun stop() {
        synchronized(lock) {
            generation++
            job?.cancel()
            job = null
            buffer.clear()
            dirty = false
            _entries.value = emptyList()
        }
    }

    /** Forgets the lines read so far; reading goes on. */
    fun clear() {
        synchronized(lock) {
            buffer.clear()
            dirty = false
            _entries.value = emptyList()
        }
    }

    private fun add(entry: LogEntry, gen: Int) {
        synchronized(lock) {
            if (gen != generation) return
            buffer.addLast(entry.copy(id = nextId++))
            if (buffer.size > capacity) buffer.removeFirst()
            dirty = true
        }
    }

    private fun publish(gen: Int) {
        synchronized(lock) {
            if (gen != generation || !dirty) return
            dirty = false
            _entries.value = buffer.toList()
        }
    }

    private fun note(level: LogLevel, message: String) = LogEntry(
        time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date()),
        pid = 0,
        tid = 0,
        level = level,
        tag = appLog.name,
        message = message,
    )

    companion object {
        const val CAPACITY = 5_000
        const val BATCH_MS = 250L
    }
}
