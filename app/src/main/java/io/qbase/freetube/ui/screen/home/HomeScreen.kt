package io.qbase.freetube.ui.screen.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import io.qbase.freetube.BuildConfig
import io.qbase.freetube.R
import io.qbase.freetube.core.model.Kiosk
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.ui.components.BrowseActions
import io.qbase.freetube.ui.components.ListItemRow
import io.qbase.freetube.ui.components.VideoCard
import io.qbase.freetube.ui.components.pagedItems

/** Home: YouTube's browse lists (kiosks). The subscriptions feed joins in M5. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    actions: BrowseActions,
    onOpenExtractorDebug: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val items = viewModel.items.collectAsLazyPagingItems()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    if (BuildConfig.DEBUG) {
                        TextButton(onClick = onOpenExtractorDebug) { Text(stringResource(R.string.debug_menu)) }
                    }
                },
            )
        },
    ) { padding ->
        val emptyText = stringResource(R.string.kiosk_empty)
        // A fresh list state per kiosk, so switching categories starts at the top.
        key(selected) {
            LazyColumn(
                state = rememberLazyListState(),
                modifier = Modifier.padding(padding),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                item(key = "kiosks") {
                    KioskChips(viewModel.kiosks, selected, onSelect = viewModel::select)
                }
                pagedItems(items, key = ListItem::url, emptyText = emptyText) { item ->
                    if (item is ListItem.Video) {
                        VideoCard(item.video, onClick = { actions.openVideo(item.video.id) })
                    } else {
                        ListItemRow(item, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun KioskChips(kiosks: List<Kiosk>, selected: Kiosk, onSelect: (Kiosk) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(kiosks) { kiosk ->
            FilterChip(
                selected = kiosk == selected,
                onClick = { onSelect(kiosk) },
                label = { Text(stringResource(kiosk.label)) },
            )
        }
    }
}

private val Kiosk.label
    get() = when (this) {
        Kiosk.LIVE -> R.string.kiosk_live
        Kiosk.GAMING -> R.string.kiosk_gaming
        Kiosk.MUSIC -> R.string.kiosk_music
        Kiosk.TRAILERS -> R.string.kiosk_trailers
        Kiosk.PODCASTS -> R.string.kiosk_podcasts
    }
