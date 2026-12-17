package io.qbase.freetube.ui.screen.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.FeedRefreshResult
import io.qbase.freetube.core.model.Kiosk
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.repository.BrowseRepository
import io.qbase.freetube.data.repository.SubscriptionRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A chip on Home: the subscriptions feed or one of YouTube's browse lists. */
sealed interface HomeSection {
    data object Subscriptions : HomeSection
    data class Browse(val kiosk: Kiosk) : HomeSection
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    browseRepository: BrowseRepository,
    private val subscriptions: SubscriptionRepository,
) : ViewModel() {

    val sections: List<HomeSection> = listOf(HomeSection.Subscriptions) + Kiosk.entries.map(HomeSection::Browse)

    /** Null until we know whether there are subscriptions: the feed is the first section only if there are. */
    private val _selected = MutableStateFlow<HomeSection?>(null)
    val selected: StateFlow<HomeSection?> = _selected.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val kioskItems: Flow<PagingData<ListItem>> = _selected
        .filterIsInstance<HomeSection.Browse>()
        .map { it.kiosk }
        .distinctUntilChanged()
        .flatMapLatest { browseRepository.kiosk(it) }
        .cachedIn(viewModelScope)

    /** Null while loading from the database. */
    val feed: StateFlow<List<VideoSummary>?> =
        subscriptions.observeFeed().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val hasSubscriptions: StateFlow<Boolean> = subscriptions.observeAll().map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val refreshing: StateFlow<Boolean> = subscriptions.refreshing
    val lastRefresh: StateFlow<FeedRefreshResult?> = subscriptions.lastRefresh

    init {
        viewModelScope.launch {
            val first = if (subscriptions.hasSubscriptions()) HomeSection.Subscriptions else HomeSection.Browse(Kiosk.LIVE)
            if (_selected.value == null) select(first)
        }
    }

    fun select(section: HomeSection) {
        _selected.value = section
        if (section == HomeSection.Subscriptions) refreshFeed(force = false)
    }

    /** Home became visible again: update the feed if it is stale. */
    fun onVisible() {
        if (_selected.value == HomeSection.Subscriptions) refreshFeed(force = false)
    }

    fun refreshFeed(force: Boolean) {
        viewModelScope.launch { subscriptions.refreshFeed(force) }
    }
}
