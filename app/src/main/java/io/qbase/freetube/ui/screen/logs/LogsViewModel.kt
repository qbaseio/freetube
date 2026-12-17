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
import io.qbase.freetube.core.logging.filterLogs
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
import kotlinx.coroutines.launch
import java.util.logging.Level
import javax.inject.Inject

data class LogsUiState(
    /** The lines the filter lets through, oldest first. */
    val entries: List<LogEntry> = emptyList(),
    /** All lines kept, before filtering. */
    val total: Int = 0,
    val minLevel: LogLevel = DEFAULT_LEVEL,
)

sealed interface LogsEvent {
    data class Share(val uri: Uri) : LogsEvent
    data object ShareFailed : LogsEvent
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

    /** The search text, kept apart from [state] so the text field updates without waiting for filtering. */
    val query: StateFlow<String> = _query.asStateFlow()

    val state: StateFlow<LogsUiState> = combine(collector.entries, minLevel, _query) { entries, level, query ->
        LogsUiState(filterLogs(entries, level, query), entries.size, level)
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

    fun clear() = collector.clear()

    /** Exports the lines the filter shows, redacted, and asks the screen to share the file. */
    fun share() {
        val shown = state.value.entries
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
