package io.qbase.freetube.ui.screen.logs

import android.content.ClipData
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.qbase.freetube.R
import io.qbase.freetube.core.logging.LogEntry
import io.qbase.freetube.core.logging.LogLevel
import io.qbase.freetube.ui.components.MessageState

/** The Logging tab (DESIGN.md §15.3), shown while Settings → Diagnostics → Record app logs is on. */
@Composable
fun LogsScreen(viewModel: LogsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val chooserTitle = stringResource(R.string.logs_share_chooser)
    val shareFailed = stringResource(R.string.logs_share_failed)
    val copyTooLarge = stringResource(R.string.logs_copy_too_large)
    val clipboard = LocalClipboard.current
    BackHandler(enabled = state.selecting, onBack = viewModel::endSelection)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is LogsEvent.Share -> {
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_STREAM, event.uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, chooserTitle))
                }
                LogsEvent.ShareFailed -> snackbar.showSnackbar(shareFailed)
                // Android shows its own confirmation for a copy.
                is LogsEvent.Copy -> clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("FreeTube logs", event.text)))
                LogsEvent.CopyTooLarge -> snackbar.showSnackbar(copyTooLarge)
            }
        }
    }
    LogsContent(
        state = state,
        query = query,
        snackbar = snackbar,
        onQueryChange = viewModel::setQuery,
        onMinLevel = viewModel::setMinLevel,
        onShare = viewModel::share,
        onClear = viewModel::clear,
        selectionActions = SelectionActions(
            start = viewModel::startSelection,
            toggle = viewModel::toggleSelected,
            selectAll = viewModel::selectAll,
            copy = viewModel::copySelection,
            end = viewModel::endSelection,
        ),
    )
}

/** Selecting lines to copy or share them (DESIGN.md §15.3). */
private class SelectionActions(
    val start: (Long?) -> Unit,
    val toggle: (Long) -> Unit,
    val selectAll: () -> Unit,
    val copy: () -> Unit,
    val end: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogsContent(
    state: LogsUiState,
    query: String,
    snackbar: SnackbarHostState,
    onQueryChange: (String) -> Unit,
    onMinLevel: (LogLevel) -> Unit,
    onShare: () -> Unit,
    onClear: () -> Unit,
    selectionActions: SelectionActions,
) {
    // A focused search field would take the first Back for itself, before Back ends the selection.
    val focusManager = LocalFocusManager.current
    LaunchedEffect(state.selecting) { if (state.selecting) focusManager.clearFocus() }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (state.selecting) {
                SelectionBar(state.selectedEntries.size, state.entries.isNotEmpty(), onShare, selectionActions)
                return@Scaffold
            }
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.logs_title))
                        Text(
                            pluralStringResource(R.plurals.logs_count, state.total, state.entries.size, state.total),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { selectionActions.start(null) }, enabled = state.entries.isNotEmpty()) {
                        Icon(painterResource(R.drawable.ic_checklist), contentDescription = stringResource(R.string.logs_select))
                    }
                    LevelMenu(state.minLevel, onMinLevel)
                    IconButton(onClick = onShare, enabled = state.entries.isNotEmpty()) {
                        Icon(painterResource(R.drawable.ic_share), contentDescription = stringResource(R.string.logs_share))
                    }
                    IconButton(onClick = onClear, enabled = state.total > 0) {
                        Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.logs_clear))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.logs_search)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_clear))
                        }
                    }
                },
            )
            when {
                state.entries.isNotEmpty() -> LogList(
                    entries = state.entries,
                    selection = state.selection,
                    onLongPress = { id -> if (state.selecting) selectionActions.toggle(id) else selectionActions.start(id) },
                    onTap = { id -> if (state.selecting) selectionActions.toggle(id) },
                    modifier = Modifier.fillMaxSize(),
                )
                state.total == 0 -> MessageState(stringResource(R.string.logs_empty))
                else -> MessageState(stringResource(R.string.logs_no_match))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(count: Int, hasLines: Boolean, onShare: () -> Unit, actions: SelectionActions) {
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = actions.end) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.logs_end_selection))
            }
        },
        title = {
            Text(
                if (count == 0) stringResource(R.string.logs_select_hint)
                else pluralStringResource(R.plurals.logs_selected, count, count),
            )
        },
        actions = {
            IconButton(onClick = actions.selectAll, enabled = hasLines) {
                Icon(painterResource(R.drawable.ic_select_all), contentDescription = stringResource(R.string.logs_select_all))
            }
            IconButton(onClick = actions.copy, enabled = count > 0) {
                Icon(painterResource(R.drawable.ic_content_copy), contentDescription = stringResource(R.string.logs_copy))
            }
            IconButton(onClick = onShare, enabled = count > 0) {
                Icon(painterResource(R.drawable.ic_share), contentDescription = stringResource(R.string.logs_share))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

@Composable
private fun LevelMenu(selected: LogLevel, onSelect: (LogLevel) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_filter_list), contentDescription = stringResource(R.string.logs_level))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LogLevel.entries.filter { it != LogLevel.ASSERT }.forEach { level ->
                DropdownMenuItem(
                    text = { Text(stringResource(level.label)) },
                    onClick = {
                        onSelect(level)
                        open = false
                    },
                    leadingIcon = {
                        if (level == selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                    },
                )
            }
        }
    }
}

/**
 * Newest line at the bottom. The list follows new lines until the user scrolls up, and follows again once they
 * are back at the bottom or tap "Jump to latest". While lines are being selected ([selection] not null) it holds
 * still, so the lines don't move under the user's finger.
 */
@Composable
private fun LogList(
    entries: List<LogEntry>,
    selection: Set<Long>?,
    onLongPress: (Long) -> Unit,
    onTap: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val selecting = selection != null
    var follow by rememberSaveable { mutableStateOf(true) }
    // Only the user's own scrolling goes through nested scroll; the list's own jumps to the end don't.
    val userScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0) follow = false // toward older lines
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.canScrollForward }.collect { canScrollForward -> if (!canScrollForward) follow = true }
    }
    LaunchedEffect(entries.lastOrNull()?.id, follow, selecting) {
        if (follow && !selecting && entries.isNotEmpty()) listState.scrollToItem(entries.lastIndex)
    }
    Box(modifier) {
        LazyColumn(Modifier.fillMaxSize().nestedScroll(userScroll), state = listState) {
            items(entries, key = { it.id }) { entry ->
                LogRow(
                    entry = entry,
                    selected = selection?.contains(entry.id) == true,
                    onTap = { onTap(entry.id) },
                    onLongPress = { onLongPress(entry.id) },
                )
            }
        }
        if (!follow && !selecting) {
            SmallFloatingActionButton(
                onClick = { follow = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            ) {
                Icon(painterResource(R.drawable.ic_arrow_downward), contentDescription = stringResource(R.string.logs_jump_latest))
            }
        }
    }
}

@Composable
private fun LogRow(entry: LogEntry, selected: Boolean, onTap: () -> Unit, onLongPress: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val color = when (entry.level) {
        LogLevel.ERROR, LogLevel.ASSERT -> colors.error
        LogLevel.WARN -> colors.tertiary
        LogLevel.INFO -> colors.onSurface
        LogLevel.DEBUG, LogLevel.VERBOSE -> colors.onSurfaceVariant
    }
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = colors.outline)) { append("${entry.clock} ") }
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("${entry.level.letter} ${entry.tag}") }
            append(": ${entry.message}")
        },
        color = color,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 2.dp),
    )
}

@get:StringRes
private val LogLevel.label: Int
    get() = when (this) {
        LogLevel.VERBOSE -> R.string.logs_level_verbose
        LogLevel.DEBUG -> R.string.logs_level_debug
        LogLevel.INFO -> R.string.logs_level_info
        LogLevel.WARN -> R.string.logs_level_warn
        LogLevel.ERROR -> R.string.logs_level_error
        LogLevel.ASSERT -> R.string.logs_level_assert
    }
