package io.qbase.freetube.ui.screen.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.account.AccountState
import io.qbase.freetube.core.account.AccountStore
import io.qbase.freetube.core.model.HistoryEntry
import io.qbase.freetube.core.model.LocalPlaylist
import io.qbase.freetube.core.model.Subscription
import io.qbase.freetube.data.repository.HistoryRepository
import io.qbase.freetube.data.repository.LocalPlaylistRepository
import io.qbase.freetube.data.repository.SubscriptionRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
    val loaded: Boolean = false,
    val subscriptions: List<Subscription> = emptyList(),
    val recentHistory: List<HistoryEntry> = emptyList(),
    val playlists: List<LocalPlaylist> = emptyList(),
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    subscriptions: SubscriptionRepository,
    history: HistoryRepository,
    private val playlists: LocalPlaylistRepository,
    private val accountStore: AccountStore,
) : ViewModel() {

    /** The optional YouTube login (DESIGN.md §5.3). */
    val account: StateFlow<AccountState> = accountStore.state

    val state: StateFlow<LibraryUiState> = combine(
        subscriptions.observeAll(),
        history.observeRecent(RECENT_HISTORY),
        playlists.observeAll(),
    ) { subs, recent, lists -> LibraryUiState(loaded = true, subs, recent, lists) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun createPlaylist(name: String) {
        viewModelScope.launch { playlists.create(name) }
    }

    fun signOut() {
        viewModelScope.launch { accountStore.signOut() }
    }

    private companion object {
        const val RECENT_HISTORY = 12
    }
}

@HiltViewModel
class SubscriptionsViewModel @Inject constructor(
    private val repository: SubscriptionRepository,
) : ViewModel() {
    val subscriptions: StateFlow<List<Subscription>?> =
        repository.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun unsubscribe(url: String) {
        viewModelScope.launch { repository.unsubscribe(url) }
    }
}

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val repository: HistoryRepository,
) : ViewModel() {
    val entries: StateFlow<List<HistoryEntry>?> =
        repository.observeRecent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun remove(videoId: String) {
        viewModelScope.launch { repository.remove(videoId) }
    }

    fun clear() {
        viewModelScope.launch { repository.clear() }
    }
}
