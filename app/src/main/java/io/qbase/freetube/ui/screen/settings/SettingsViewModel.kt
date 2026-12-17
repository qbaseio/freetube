package io.qbase.freetube.ui.screen.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.data.prefs.Settings
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.data.repository.DownloadRepository
import io.qbase.freetube.download.storage.DownloadFolder
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Settings (DESIGN.md §10). Each change is written to DataStore at once; readers pick it up from the flow. */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val folder: DownloadFolder,
    private val downloads: DownloadRepository,
) : ViewModel() {

    /** Null until loaded. */
    val settings: StateFlow<Settings?> = repository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Whether the app can use Download/FreeTube, the one download folder (DESIGN.md §6.7). */
    private val _folderUsable = MutableStateFlow(true)
    val folderUsable: StateFlow<Boolean> = _folderUsable.asStateFlow()

    private val _folderEvents = Channel<FolderEvent>(Channel.BUFFERED)
    val folderEvents: Flow<FolderEvent> = _folderEvents.receiveAsFlow()

    sealed interface FolderEvent {
        data class NeedGrant(val folderExists: Boolean) : FolderEvent
        data object WrongFolder : FolderEvent
        data object Unusable : FolderEvent
    }

    fun refreshFolder() {
        viewModelScope.launch { _folderUsable.value = folder.isUsable() }
    }

    /** Creates Download/FreeTube if needed; the screen then explains and opens the picker. */
    fun requestGrant() {
        viewModelScope.launch { _folderEvents.send(FolderEvent.NeedGrant(folder.prepare())) }
    }

    fun update(transform: (Settings) -> Settings) {
        viewModelScope.launch { repository.update(transform) }
    }

    fun onFolderPicked(tree: Uri) {
        viewModelScope.launch {
            when {
                !folder.grant(tree) -> _folderEvents.send(FolderEvent.WrongFolder)
                folder.isUsable() -> downloads.retryFolderFailures()
                else -> _folderEvents.send(FolderEvent.Unusable)
            }
            refreshFolder()
        }
    }
}
