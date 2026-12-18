package io.qbase.freetube.ui.screen.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import io.qbase.freetube.R
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.SearchFilter
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.ListItemRow
import io.qbase.freetube.ui.components.MessageState
import io.qbase.freetube.ui.components.pagedItems

@Composable
fun SearchScreen(
    actions: BrowseActions,
    /** Shows a back arrow before the field (Search is opened from Home and Subscriptions). */
    onBack: (() -> Unit)? = null,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val leaveField = {
        keyboard?.hide()
        focusManager.clearFocus(force = true)
    }

    BackHandler(enabled = state.editing && state.submitted != null) {
        leaveField()
        viewModel.onEditCancel()
    }

    Scaffold(
        topBar = {
            SearchField(
                query = state.query,
                requestFocus = state.submitted == null,
                onQueryChange = viewModel::onQueryChange,
                onFocus = viewModel::onEditStart,
                onBack = onBack,
                onSubmit = {
                    leaveField()
                    viewModel.submit()
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.showSuggestions) {
                SuggestionList(
                    suggestions = suggestions,
                    emptyQuery = state.query.isBlank(),
                    onPick = {
                        leaveField()
                        viewModel.submit(it)
                    },
                    onFill = viewModel::onQueryChange,
                    onRemove = viewModel::removeFromHistory,
                )
            } else {
                val submitted = state.submitted ?: return@Column
                FilterChips(submitted.filter, viewModel::onFilterChange)
                val results = viewModel.results.collectAsLazyPagingItems()
                val emptyText = stringResource(R.string.search_no_results)
                // A fresh list state for every search, so new results start at the top.
                key(submitted) {
                    LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 16.dp)) {
                        pagedItems(results, key = ListItem::url, emptyText = emptyText) {
                            ListItemRow(it, actions)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    requestFocus: Boolean,
    onQueryChange: (String) -> Unit,
    onFocus: () -> Unit,
    onSubmit: () -> Unit,
    onBack: (() -> Unit)?,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (requestFocus) focusRequester.requestFocus() }

    Row(
        Modifier.statusBarsPadding().padding(start = if (onBack != null) 4.dp else 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
            }
        }
        TextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_clear))
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) onFocus() },
        )
    }
}

@Composable
private fun SuggestionList(
    suggestions: List<Suggestion>,
    emptyQuery: Boolean,
    onPick: (String) -> Unit,
    onFill: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    if (suggestions.isEmpty() && emptyQuery) {
        MessageState(stringResource(R.string.search_start))
        return
    }
    LazyColumn {
        items(suggestions, key = { (if (it.fromHistory) "h:" else "r:") + it.text }) { suggestion ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(suggestion.text) }
                    .padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    painterResource(if (suggestion.fromHistory) R.drawable.ic_history else R.drawable.ic_search),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    suggestion.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(vertical = 14.dp),
                )
                if (suggestion.fromHistory) {
                    IconButton(onClick = { onRemove(suggestion.text) }) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.search_remove_from_history),
                        )
                    }
                }
                IconButton(onClick = { onFill(suggestion.text) }) {
                    Icon(painterResource(R.drawable.ic_north_west), contentDescription = stringResource(R.string.search_fill_query))
                }
            }
        }
    }
}

@Composable
private fun FilterChips(selected: SearchFilter, onSelect: (SearchFilter) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(SearchFilter.entries) { filter ->
            FilterChip(
                selected = filter == selected,
                onClick = { onSelect(filter) },
                label = { Text(stringResource(filter.label)) },
            )
        }
    }
}

private val SearchFilter.label
    get() = when (this) {
        SearchFilter.ALL -> R.string.search_filter_all
        SearchFilter.VIDEOS -> R.string.search_filter_videos
        SearchFilter.CHANNELS -> R.string.search_filter_channels
        SearchFilter.PLAYLISTS -> R.string.search_filter_playlists
    }
