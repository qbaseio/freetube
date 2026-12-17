package io.qbase.freetube.ui.screen.logs

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.logging.LogCollector
import io.qbase.freetube.core.logging.LogEntry
import io.qbase.freetube.core.logging.LogExporter
import io.qbase.freetube.core.logging.LogLevel
import io.qbase.freetube.core.logging.appLog
import io.qbase.freetube.core.logging.MAX_COPY_CHARS
import io.qbase.freetube.core.logging.filterLogs
import io.qbase.freetube.core.logging.formatLogCopy
import io.qbase.freetube.core.util.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.logging.Level
import javax.inject.Inject

data class LogsUiState(
    /** The lines the filter lets through, oldest first. */
    val entries: List<LogEntry> = emptyList(),
    /** All lines kept, before filtering. */
    val total: Int = 0,
    val minLevel: LogLevel = DEFAULT_LEVEL,
    /** Ids of the selected lines while selecting (lines can be selected, then copied); null otherwise. */
    val selection: Set<Long>? = null,
) {
    val selecting: Boolean get() = selection != null

    /** The shown lines that are selected, in order. */
    val selectedEntries: List<LogEntry> get() = selection?.let { sel -> entries.filter { it.id in sel } }.orEmpty()
}

sealed interface LogsEvent {
    data class Share(val uri: Uri) : LogsEvent
    data object ShareFailed : LogsEvent
    data class Copy(val text: String) : LogsEvent
    data object CopyTooLarge : LogsEvent
}

private val DEFAULT_LEVEL = LogLevel.DEBUG

/** The Logging tab (DESIGN.md §15.3). The filter lives here and isn't persisted. */
@HiltViewModel
class LogsViewModel @Inject constructor(
    private val collector: LogCollector,
    private val exporter: LogExporter,
    @param:IoDispatcher io: CoroutineDispatcher,
) : ViewModel() {

    private val minLevel = MutableStateFlow(DEFAULT_LEVEL)
    private val _query = MutableStateFlow("")
    private val selection = MutableStateFlow<Set<Long>?>(null)

    /** The search text, kept apart from [state] so the text field updates without waiting for filtering. */
    val query: StateFlow<String> = _query.asStateFlow()

    val state: StateFlow<LogsUiState> = combine(collector.entries, minLevel, _query, selection) { entries, level, query, sel ->
        LogsUiState(filterLogs(entries, level, query), entries.size, level, sel)
    }
        .flowOn(io)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LogsUiState())

    private val _events = Channel<LogsEvent>(Channel.BUFFERED)
    val events: Flow<LogsEvent> = _events.receiveAsFlow()

    fun setMinLevel(level: LogLevel) {
        minLevel.value = level
    }

    fun setQuery(query: String) {
        _query.value = query
    }

    fun clear() {
        selection.value = null
        collector.clear()
    }

    /** Starts selecting, with [id]'s line selected (long press) or none (the Select button). */
    fun startSelection(id: Long? = null) {
        selection.value = setOfNotNull(id)
    }

    fun toggleSelected(id: Long) {
        selection.update { sel -> sel?.let { if (id in it) it - id else it + id } }
    }

    /** Selects every shown line. */
    fun selectAll() {
        selection.value = state.value.entries.mapTo(HashSet()) { it.id }
    }

    fun endSelection() {
        selection.value = null
    }

    /** Copies the selected shown lines, redacted, and stops selecting; too many lines ask for Share instead. */
    fun copySelection() {
        val text = formatLogCopy(state.value.selectedEntries)
        if (text.isEmpty()) return
        val event = if (text.length > MAX_COPY_CHARS) LogsEvent.CopyTooLarge else LogsEvent.Copy(text)
        if (event is LogsEvent.Copy) selection.value = null
        _events.trySend(event)
    }

    /** Exports the selected lines, or else all the filter shows, redacted, and asks the screen to share the file. */
    fun share() {
        val shown = state.value.let { s -> s.selectedEntries.ifEmpty { s.entries } }
        viewModelScope.launch {
            val event = try {
                LogsEvent.Share(exporter.export(shown))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                appLog.log(Level.WARNING, "Couldn't export logs", e)
                LogsEvent.ShareFailed
            }
            _events.send(event)
        }
    }
}
