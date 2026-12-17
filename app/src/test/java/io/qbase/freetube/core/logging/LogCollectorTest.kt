package io.qbase.freetube.core.logging

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LogCollectorTest {

    private fun line(n: Int, level: Char = 'I') = "12-16 11:49:03.123  100  101 $level Tag: line $n"

    /** A source fed by the test; counts how often it was started and stopped. */
    private class FakeSource : LogSource {
        val lines = Channel<String>(Channel.UNLIMITED)
        var started = 0
        var stopped = 0
        override fun lines() = flow {
            started++
            try {
                lines.receiveAsFlow().collect { emit(it) }
                awaitCancellation()
            } finally {
                stopped++
            }
        }
    }

    private fun TestScope.collector(source: LogSource, capacity: Int = 3) =
        LogCollector(source, StandardTestDispatcher(testScheduler), capacity, batchMs = 250)

    @Test
    fun publishesInBatches() = runTest {
        val source = FakeSource()
        val collector = collector(source)
        collector.start()
        runCurrent()
        source.lines.send(line(1))
        source.lines.send(line(2))
        runCurrent()
        assertEquals(emptyList<LogEntry>(), collector.entries.value) // not yet: waits for the batch
        advanceTimeBy(251)
        assertEquals(listOf("line 1", "line 2"), collector.entries.value.map { it.message })
        collector.stop()
    }

    @Test
    fun keepsOnlyTheNewestLinesAndGivesIdsInOrder() = runTest {
        val source = FakeSource()
        val collector = collector(source, capacity = 3)
        collector.start()
        runCurrent()
        (1..5).forEach { source.lines.send(line(it)) }
        advanceTimeBy(251)
        val entries = collector.entries.value
        assertEquals(listOf("line 3", "line 4", "line 5"), entries.map { it.message })
        assertEquals(listOf(2L, 3L, 4L), entries.map { it.id })
        collector.stop()
    }

    @Test
    fun skipsLinesThatArentEntries() = runTest {
        val source = FakeSource()
        val collector = collector(source)
        collector.start()
        runCurrent()
        source.lines.send("--------- beginning of main")
        source.lines.send(line(1, 'E'))
        advanceTimeBy(251)
        assertEquals(listOf(LogLevel.ERROR), collector.entries.value.map { it.level })
        collector.stop()
    }

    @Test
    fun stopEndsTheSourceAndForgetsLines() = runTest {
        val source = FakeSource()
        val collector = collector(source)
        collector.start()
        collector.start() // already running: no second reader
        runCurrent()
        source.lines.send(line(1))
        advanceTimeBy(251)
        assertEquals(1, collector.entries.value.size)

        collector.stop()
        runCurrent()
        assertEquals(1, source.started)
        assertEquals(1, source.stopped)
        assertEquals(emptyList<LogEntry>(), collector.entries.value)

        // Lines sent after the stop never show up.
        source.lines.send(line(2))
        advanceTimeBy(1_000)
        assertEquals(emptyList<LogEntry>(), collector.entries.value)
    }

    @Test
    fun clearKeepsReading() = runTest {
        val source = FakeSource()
        val collector = collector(source)
        collector.start()
        runCurrent()
        source.lines.send(line(1))
        advanceTimeBy(251)
        collector.clear()
        assertEquals(emptyList<LogEntry>(), collector.entries.value)
        source.lines.send(line(2))
        advanceTimeBy(251)
        assertEquals(listOf("line 2"), collector.entries.value.map { it.message })
        collector.stop()
    }

    @Test
    fun aFailingSourceShowsAsAnErrorLine() = runTest {
        val collector = collector(LogSource { flow { throw java.io.IOException("no logcat") } })
        collector.start()
        advanceTimeBy(251)
        val entries = collector.entries.value
        assertEquals(1, entries.size)
        assertEquals(LogLevel.ERROR, entries[0].level)
        assertTrue(entries[0].message.contains("no logcat"))
        collector.stop()
    }
}
