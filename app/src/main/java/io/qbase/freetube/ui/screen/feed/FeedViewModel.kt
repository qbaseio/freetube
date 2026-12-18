package io.qbase.freetube.ui.screen.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.qbase.freetube.core.model.FeedRefreshResult
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.data.repository.SubscriptionRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The Subscriptions tab: the latest uploads of subscribed channels (DESIGN.md §5.4). */
@HiltViewModel
class FeedViewModel @Inject constructor(
    private val subscriptions: SubscriptionRepository,
) : ViewModel() {

    /** Null while loading from the database. */
    val feed: StateFlow<List<VideoSummary>?> =
        subscriptions.observeFeed().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Null while loading from the database. */
    val channels = subscriptions.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val refreshing: StateFlow<Boolean> = subscriptions.refreshing
    val lastRefresh: StateFlow<FeedRefreshResult?> = subscriptions.lastRefresh

    /** The tab became visible: update the feed if it is stale. */
    fun onVisible() = refreshFeed(force = false)

    fun refreshFeed(force: Boolean) {
        viewModelScope.launch { subscriptions.refreshFeed(force) }
    }
}
