package io.qbase.freetube.data.repository.paging

import androidx.paging.PagingSource
import androidx.paging.PagingState
import io.qbase.freetube.core.model.AppException
import io.qbase.freetube.core.model.ItemPage
import io.qbase.freetube.core.model.PageCursor
import io.qbase.freetube.data.extractor.toAppError
import kotlin.coroutines.cancellation.CancellationException

/**
 * Paging over the extractor's continuation cursors. A null key loads the first page.
 *
 * YouTube sometimes repeats an item on a later page; repeats are dropped (by [keyOf]) because
 * duplicate keys crash lazy lists. Errors surface as [AppException] in `LoadState.Error`.
 */
class CursorPagingSource<T : Any>(
    private val keyOf: (T) -> Any,
    private val loadPage: suspend (PageCursor?) -> ItemPage<T>,
) : PagingSource<PageCursor, T>() {

    private val seen = HashSet<Any>()

    override suspend fun load(params: LoadParams<PageCursor>): LoadResult<PageCursor, T> = try {
        val page = loadPage(params.key)
        val fresh = synchronized(seen) { page.items.filter { seen.add(keyOf(it)) } }
        LoadResult.Page(data = fresh, prevKey = null, nextKey = page.next)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LoadResult.Error(e as? AppException ?: AppException(e.toAppError()))
    }

    /** Continuation cursors can't be re-entered mid-list, so a refresh always restarts from the first page. */
    override fun getRefreshKey(state: PagingState<PageCursor, T>): PageCursor? = null
}
