package io.qbase.freetube.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import io.qbase.freetube.R
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.AppException

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
fun ErrorState(error: AppError, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(error.message(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
        if (onRetry != null) BotCheckButton(error, onSolved = onRetry)
        if (onRetry != null) OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
    }
}

@Composable
fun MessageState(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun FullScreenLoading() = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

@Composable
fun FullScreenError(error: AppError, onRetry: () -> Unit) =
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ErrorState(error, onRetry) }

fun Throwable.asAppError(): AppError = (this as? AppException)?.error ?: AppError.ExtractionBroken(message)

/**
 * Items of a paged list plus its loading, error and empty states (first page and further pages).
 * Items are keyed by [key]; the paging source already drops duplicates.
 */
fun <T : Any> LazyListScope.pagedItems(
    items: LazyPagingItems<T>,
    key: (T) -> Any,
    emptyText: String,
    itemContent: @Composable (T) -> Unit,
) {
    when (val refresh = items.loadState.refresh) {
        is LoadState.Loading -> if (items.itemCount == 0) {
            item(key = "refresh-loading") { LoadingState() }
            return
        }
        is LoadState.Error -> if (items.itemCount == 0) {
            item(key = "refresh-error") { ErrorState(refresh.error.asAppError(), onRetry = items::retry) }
            return
        }
        is LoadState.NotLoading -> if (items.itemCount == 0 && items.loadState.append.endOfPaginationReached) {
            item(key = "empty") { MessageState(emptyText) }
            return
        }
    }

    items(count = items.itemCount, key = items.itemKey(key)) { index ->
        items[index]?.let { itemContent(it) }
    }

    when (val append = items.loadState.append) {
        is LoadState.Loading -> item(key = "append-loading") { LoadingState() }
        is LoadState.Error -> item(key = "append-error") { ErrorState(append.error.asAppError(), onRetry = items::retry) }
        is LoadState.NotLoading -> Unit
    }
}
