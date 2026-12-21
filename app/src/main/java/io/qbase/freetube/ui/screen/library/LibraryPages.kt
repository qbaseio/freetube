package io.qbase.freetube.ui.screen.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.qbase.freetube.R
import io.qbase.freetube.ui.components.Avatar
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.FullScreenLoading
import io.qbase.freetube.ui.components.MessageState
import io.qbase.freetube.ui.components.VideoRow
import io.qbase.freetube.ui.components.videoCountText
import io.qbase.freetube.ui.library.PlaylistNameDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = { actions() },
            )
        },
        content = content,
    )
}

/** Full watch history, newest first, with where the user stopped. */
@Composable
fun HistoryScreen(actions: BrowseActions, onBack: () -> Unit, viewModel: HistoryViewModel = hiltViewModel()) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.history_clear_title),
            text = stringResource(R.string.history_clear_text),
            confirm = stringResource(R.string.action_clear),
            onConfirm = {
                confirmClear = false
                viewModel.clear()
            },
            onDismiss = { confirmClear = false },
        )
    }
    PageScaffold(
        title = stringResource(R.string.library_history),
        onBack = onBack,
        actions = {
            if (!entries.isNullOrEmpty()) {
                TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.action_clear)) }
            }
        },
    ) { padding ->
        val list = entries
        Box(Modifier.padding(padding)) {
            when {
                list == null -> FullScreenLoading()
                list.isEmpty() -> MessageState(stringResource(R.string.library_empty_history))
                else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(list, key = { it.video.id }) { entry ->
                        VideoRow(
                            video = entry.video,
                            onClick = { actions.openVideo(entry.video.id) },
                            progress = entry.progress,
                            trailing = {
                                IconButton(onClick = { viewModel.remove(entry.video.id) }) {
                                    Icon(
                                        painterResource(R.drawable.ic_close),
                                        contentDescription = stringResource(R.string.history_remove),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** All subscriptions; tap to open the channel. */
@Composable
fun SubscriptionsScreen(actions: BrowseActions, onBack: () -> Unit, viewModel: SubscriptionsViewModel = hiltViewModel()) {
    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
    PageScaffold(title = stringResource(R.string.library_subscriptions), onBack = onBack) { padding ->
        val list = subscriptions
        Box(Modifier.padding(padding)) {
            when {
                list == null -> FullScreenLoading()
                list.isEmpty() -> MessageState(stringResource(R.string.library_empty_subscriptions))
                else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(list, key = { it.url }) { sub ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { actions.openChannel(sub.url) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Avatar(sub.avatarUrl, Modifier.size(48.dp))
                            Text(
                                sub.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(onClick = { viewModel.unsubscribe(sub.url) }) {
                                Text(stringResource(R.string.action_subscribed))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A playlist kept on the device: play all, play from an entry, remove entries, rename, delete. */
@Composable
fun LocalPlaylistScreen(actions: BrowseActions, onBack: () -> Unit, viewModel: LocalPlaylistViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var menu by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val loaded = state as? LocalPlaylistUiState.Loaded

    LaunchedEffect(state) { if (state == LocalPlaylistUiState.Gone) onBack() }
    if (renaming && loaded != null) {
        PlaylistNameDialog(
            title = stringResource(R.string.playlist_rename_title),
            confirm = stringResource(R.string.action_rename),
            initial = loaded.name,
            onConfirm = {
                renaming = false
                viewModel.rename(it)
            },
            onDismiss = { renaming = false },
        )
    }
    if (deleting && loaded != null) {
        ConfirmDialog(
            title = stringResource(R.string.playlist_delete_title, loaded.name),
            text = stringResource(R.string.playlist_delete_text),
            confirm = stringResource(R.string.action_delete),
            onConfirm = {
                deleting = false
                viewModel.delete()
            },
            onDismiss = { deleting = false },
        )
    }

    PageScaffold(
        title = loaded?.name.orEmpty(),
        onBack = onBack,
        actions = {
            if (loaded != null) {
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.video_menu))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_rename)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                            onClick = {
                                menu = false
                                renaming = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
                            onClick = {
                                menu = false
                                deleting = true
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (val s = state) {
                LocalPlaylistUiState.Loading, LocalPlaylistUiState.Gone -> FullScreenLoading()
                is LocalPlaylistUiState.Loaded -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    item(key = "header") {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                videoCountText(s.videos.size.toLong()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (s.videos.isNotEmpty()) {
                                FilledTonalButton(
                                    onClick = {
                                        viewModel.playAll()
                                        actions.openPlaylistVideo(s.videos.first().id)
                                    },
                                    modifier = Modifier.padding(top = 8.dp),
                                ) {
                                    Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.action_play_all))
                                }
                            }
                        }
                    }
                    if (s.videos.isEmpty()) {
                        item(key = "empty") { MessageState(stringResource(R.string.local_playlist_empty)) }
                    }
                    itemsIndexed(s.videos, key = { _, video -> video.id }) { index, video ->
                        VideoRow(
                            video = video,
                            onClick = {
                                viewModel.playAll(startIndex = index)
                                actions.openPlaylistVideo(video.id)
                            },
                            trailing = {
                                IconButton(onClick = { viewModel.remove(video.id) }) {
                                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_remove))
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
