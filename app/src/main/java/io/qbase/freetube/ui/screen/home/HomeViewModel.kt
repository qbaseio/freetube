package io.qbase.freetube.ui.screen.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.Kiosk
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.data.repository.BrowseRepository
import io.qbase.freetube.data.repository.SubscriptionRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Home: YouTube's browse lists (kiosks). The subscriptions feed has its own tab (FeedViewModel). */
@HiltViewModel
class HomeViewModel @Inject constructor(
    browseRepository: BrowseRepository,
    subscriptions: SubscriptionRepository,
) : ViewModel() {

    val categories: List<Kiosk> = Kiosk.entries

    private val _selected = MutableStateFlow(Kiosk.LIVE)
    val selected: StateFlow<Kiosk> = _selected.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val kioskItems: Flow<PagingData<ListItem>> = _selected
        .flatMapLatest { browseRepository.kiosk(it) }
        .cachedIn(viewModelScope)

    /** Null while loading: the "Try searching" card shows only once we know there are no subscriptions. */
    val hasSubscriptions: StateFlow<Boolean?> = subscriptions.observeAll().map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun select(kiosk: Kiosk) {
        _selected.value = kiosk
    }
}
