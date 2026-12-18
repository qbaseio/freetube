package io.qbase.freetube.ui.screen.home

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import io.qbase.freetube.BuildConfig
import io.qbase.freetube.R
import io.qbase.freetube.core.model.Kiosk
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.ui.components.BrandTopBar
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.ListItemRow
import io.qbase.freetube.ui.components.VideoCard
import io.qbase.freetube.ui.components.pagedItems

/**
 * Home, laid out like YouTube's: a header that hides on scroll, a row of category chips led by an
 * Explore button, and full-width video cards (DESIGN.md §5.1). With no subscriptions it first invites
 * the user to search, as YouTube does with no watch history.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    actions: BrowseActions,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenExtractorDebug: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val kioskItems = viewModel.kioskItems.collectAsLazyPagingItems()
    val hasSubscriptions by viewModel.hasSubscriptions.collectAsStateWithLifecycle()
    var exploreOpen by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column {
                BrandTopBar(
                    onOpenSearch = null,
                    onOpenSettings = onOpenSettings,
                    scrollBehavior = scrollBehavior,
                    actions = {
                        if (BuildConfig.DEBUG) {
                            IconButton(onClick = onOpenExtractorDebug) {
                                Icon(painterResource(R.drawable.ic_bug_report), contentDescription = stringResource(R.string.debug_menu))
                            }
                        }
                    },
                )
                CategoryChips(
                    categories = viewModel.categories,
                    selected = selected,
                    onSelect = viewModel::select,
                    onExplore = { exploreOpen = true },
                )
            }
        },
    ) { padding ->
        val emptyText = stringResource(R.string.kiosk_empty)
        PullToRefreshBox(
            isRefreshing = kioskItems.loadState.refresh is LoadState.Loading && kioskItems.itemCount > 0,
            onRefresh = kioskItems::refresh,
            modifier = Modifier.padding(padding),
        ) {
            // A fresh list state per category, so switching categories starts at the top.
            key(selected) {
                LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)) {
                    item(key = "search") { SearchPill(onOpenSearch) }
                    if (hasSubscriptions == false) {
                        item(key = "welcome") { TrySearchingCard() }
                    }
                    pagedItems(kioskItems, key = ListItem::url, emptyText = emptyText) { item ->
                        if (item is ListItem.Video) {
                            VideoCard(
                                item.video,
                                onClick = { actions.openVideo(item.video.id) },
                                onMenu = { actions.openVideoMenu(item.video) },
                            )
                        } else {
                            ListItemRow(item, actions)
                        }
                    }
                }
            }
        }
    }

    if (exploreOpen) {
        ExploreSheet(
            categories = viewModel.categories,
            selected = selected,
            onSelect = {
                viewModel.select(it)
                exploreOpen = false
            },
            onDismiss = { exploreOpen = false },
        )
    }
}

@Composable
private fun CategoryChips(categories: List<Kiosk>, selected: Kiosk, onSelect: (Kiosk) -> Unit, onExplore: () -> Unit) {
    LazyRow(
        modifier = Modifier.background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "explore") {
            Box(
                Modifier
                    .size(width = 40.dp, height = 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(onClick = onExplore),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_explore), contentDescription = stringResource(R.string.explore), modifier = Modifier.size(20.dp))
            }
        }
        items(categories, key = { it.name }) { kiosk ->
            CategoryChip(stringResource(kiosk.label), selected = kiosk == selected, onClick = { onSelect(kiosk) })
        }
    }
}

/** YouTube's chip: a grey rounded rectangle, black (white in dark theme) when selected. */
@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.onSurface else colors.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = if (selected) colors.surface else colors.onSurface,
        )
    }
}

/** Home's way into Search (its header has no search icon): a pill that looks like a search field. */
@Composable
private fun SearchPill(onOpenSearch: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .padding(horizontal = 12.dp)
            .padding(top = 8.dp, bottom = 16.dp)
            .fillMaxWidth()
            .height(40.dp)
            .clip(CircleShape)
            .background(colors.surfaceVariant)
            .clickable(onClick = onOpenSearch)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.home_search_hint), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Shown while there are no subscriptions, as YouTube does with no watch history. */
@Composable
private fun TrySearchingCard() {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 12.dp).padding(top = 8.dp, bottom = 20.dp)) {
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.home_try_searching_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.home_try_searching_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** The categories as a list with icons, like YouTube's Explore menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExploreSheet(categories: List<Kiosk>, selected: Kiosk, onSelect: (Kiosk) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(
                stringResource(R.string.explore),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            categories.forEach { kiosk ->
                val isSelected = kiosk == selected
                ListItem(
                    headlineContent = {
                        Text(stringResource(kiosk.label), fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                    },
                    leadingContent = { Icon(painterResource(kiosk.icon), contentDescription = null) },
                    colors = ListItemDefaults.colors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                    ),
                    modifier = Modifier.clickable { onSelect(kiosk) },
                )
            }
        }
    }
}

@get:StringRes
private val Kiosk.label
    get() = when (this) {
        Kiosk.LIVE -> R.string.kiosk_live
        Kiosk.GAMING -> R.string.kiosk_gaming
        Kiosk.MUSIC -> R.string.kiosk_music
        Kiosk.TRAILERS -> R.string.kiosk_trailers
        Kiosk.PODCASTS -> R.string.kiosk_podcasts
    }

@get:DrawableRes
private val Kiosk.icon
    get() = when (this) {
        Kiosk.LIVE -> R.drawable.ic_live
        Kiosk.GAMING -> R.drawable.ic_gaming
        Kiosk.MUSIC -> R.drawable.ic_music
        Kiosk.TRAILERS -> R.drawable.ic_movie
        Kiosk.PODCASTS -> R.drawable.ic_podcasts
    }
