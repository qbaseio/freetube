package io.qbase.freetube.ui.screen.channel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.ChannelDetail
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.Outcome
import io.qbase.freetube.data.repository.BrowseRepository
import io.qbase.freetube.data.repository.SubscriptionRepository
import io.qbase.freetube.core.model.ChannelRef
import io.qbase.freetube.ui.navigation.ChannelRoute
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ChannelUiState {
    data object Loading : ChannelUiState
    data class Error(val error: AppError) : ChannelUiState
    data class Loaded(val channel: ChannelDetail) : ChannelUiState
}

@HiltViewModel
class ChannelViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: BrowseRepository,
    private val subscriptions: SubscriptionRepository,
) : ViewModel() {

    private val url = savedStateHandle.toRoute<ChannelRoute>().url

    private val _state = MutableStateFlow<ChannelUiState>(ChannelUiState.Loading)
    val state: StateFlow<ChannelUiState> = _state.asStateFlow()

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val tabItems: Flow<PagingData<ListItem>> =
        combine(_state, _selectedTab) { state, index -> (state as? ChannelUiState.Loaded)?.channel?.tabs?.getOrNull(index) }
            .filterNotNull()
            .distinctUntilChanged()
            .flatMapLatest { repository.channelTab(it) }
            .cachedIn(viewModelScope)

    /** Keyed by the loaded channel's canonical URL (the route may hold another form). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val isSubscribed: StateFlow<Boolean> = _state
        .map { (it as? ChannelUiState.Loaded)?.channel?.url }
        .distinctUntilChanged()
        .flatMapLatest { url -> if (url == null) flowOf(false) else subscriptions.observeIsSubscribed(url) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        load()
    }

    fun toggleSubscription() {
        val channel = (_state.value as? ChannelUiState.Loaded)?.channel ?: return
        viewModelScope.launch {
            if (isSubscribed.value) {
                subscriptions.unsubscribe(channel.url)
            } else {
                subscriptions.subscribe(ChannelRef(channel.url, channel.name, channel.avatarUrl))
            }
        }
    }

    fun load() {
        _state.value = ChannelUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = repository.channel(url)) {
                is Outcome.Success -> ChannelUiState.Loaded(result.value)
                is Outcome.Failure -> ChannelUiState.Error(result.error)
            }
        }
    }

    fun selectTab(index: Int) {
        _selectedTab.value = index
    }
}
