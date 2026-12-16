package io.qbase.freetube.ui.screen.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.core.model.SearchFilter
import io.qbase.freetube.data.repository.SearchRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    /** The query whose results are shown; null before the first search. */
    val submitted: Submitted? = null,
    /** True while the user edits the query: suggestions are shown instead of results. */
    val editing: Boolean = true,
) {
    data class Submitted(val query: String, val filter: SearchFilter)

    val filter: SearchFilter get() = submitted?.filter ?: SearchFilter.ALL
    val showSuggestions: Boolean get() = editing || submitted == null
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: SearchRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private val remoteSuggestions: Flow<List<String>> = _state
        .mapLatest { it.query.trim() }
        .distinctUntilChanged()
        .debounce(SUGGESTION_DEBOUNCE_MS)
        .mapLatest { q ->
            if (q.isEmpty()) emptyList()
            else (repository.suggestions(q) as? Outcome.Success)?.value.orEmpty()
        }

    val suggestions: StateFlow<List<Suggestion>> =
        combine(_state, repository.history(), remoteSuggestions) { state, history, remote ->
            mergeSuggestions(state.query, history, remote)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val results: Flow<PagingData<ListItem>> = _state
        .mapLatest { it.submitted }
        .filterNotNull()
        .distinctUntilChanged()
        .flatMapLatest { repository.search(it.query, it.filter) }
        .cachedIn(viewModelScope)

    fun onQueryChange(query: String) = _state.update { it.copy(query = query, editing = true) }

    fun onEditStart() = _state.update { it.copy(editing = true) }

    /** Back while editing returns to the current results, if any. */
    fun onEditCancel() = _state.update {
        if (it.submitted != null) it.copy(query = it.submitted.query, editing = false) else it
    }

    fun submit(query: String = _state.value.query) {
        val q = query.trim()
        if (q.isEmpty()) return
        _state.update { it.copy(query = q, editing = false, submitted = SearchUiState.Submitted(q, it.filter)) }
        viewModelScope.launch { repository.addToHistory(q) }
    }

    fun onFilterChange(filter: SearchFilter) = _state.update { state ->
        state.copy(submitted = state.submitted?.copy(filter = filter))
    }

    fun removeFromHistory(query: String) {
        viewModelScope.launch { repository.removeFromHistory(query) }
    }

    private companion object {
        const val SUGGESTION_DEBOUNCE_MS = 250L
    }
}
