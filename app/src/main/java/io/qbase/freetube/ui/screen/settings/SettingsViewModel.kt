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

    private val _folderName = MutableStateFlow<String?>(null)
    val folderName: StateFlow<String?> = _folderName.asStateFlow()

    private val _folderFailed = Channel<Unit>(Channel.CONFLATED)
    val folderFailed: Flow<Unit> = _folderFailed.receiveAsFlow()

    fun refreshFolder() {
        viewModelScope.launch { _folderName.value = if (folder.isUsable()) folder.displayName() else null }
    }

    fun update(transform: (Settings) -> Settings) {
        viewModelScope.launch { repository.update(transform) }
    }

    fun onFolderPicked(tree: Uri) {
        viewModelScope.launch {
            folder.grant(tree)
            if (folder.isUsable()) downloads.retryFolderFailures() else _folderFailed.send(Unit)
            refreshFolder()
        }
    }
}
