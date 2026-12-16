package io.qbase.freetube.ui.screen.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.Kiosk
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.data.repository.BrowseRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    browseRepository: BrowseRepository,
) : ViewModel() {

    val kiosks: List<Kiosk> = Kiosk.entries

    private val _selected = MutableStateFlow(Kiosk.LIVE)
    val selected: StateFlow<Kiosk> = _selected.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val items: Flow<PagingData<ListItem>> = _selected
        .flatMapLatest { browseRepository.kiosk(it) }
        .cachedIn(viewModelScope)

    fun select(kiosk: Kiosk) {
        _selected.value = kiosk
    }
}
