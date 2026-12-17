package io.qbase.freetube.data.repository.paging

import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.AppException
import io.qbase.freetube.core.model.ItemPage
import io.qbase.freetube.core.model.PageCursor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class CursorPagingSourceTest {
    private val second = PageCursor("page-2")

    private fun source(load: suspend (PageCursor?) -> ItemPage<String>) =
        CursorPagingSource(keyOf = { it }, loadPage = load)

    private fun refresh() = LoadParams.Refresh<PageCursor>(null, 20, false)
    private fun append(key: PageCursor) = LoadParams.Append(key, 20, false)

    @Test
    fun `first page loads with null key and returns next cursor`() = runTest {
        var requested: PageCursor? = PageCursor("unset")
        val result = source { requested = it; ItemPage(listOf("a", "b"), second) }.load(refresh())

        assertNull(requested)
        result as LoadResult.Page
        assertEquals(listOf("a", "b"), result.data)
        assertSame(second, result.nextKey)
        assertNull(result.prevKey)
    }

    @Test
    fun `last page has no next key`() = runTest {
        val result = source { ItemPage(listOf("a"), null) }.load(refresh()) as LoadResult.Page
        assertNull(result.nextKey)
    }

    @Test
    fun `items repeated on a later page are dropped`() = runTest {
        val src = source { if (it == null) ItemPage(listOf("a", "b"), second) else ItemPage(listOf("b", "c", "c"), null) }
        src.load(refresh())
        val page2 = src.load(append(second)) as LoadResult.Page
        assertEquals(listOf("c"), page2.data)
    }

    @Test
    fun `failures become AppException with mapped error`() = runTest {
        val result = source { throw IOException("offline") }.load(refresh())
        result as LoadResult.Error
        assertEquals(AppError.Network, (result.throwable as AppException).error)
    }

    @Test
    fun `AppException passes through unchanged`() = runTest {
        val thrown = AppException(AppError.GeoBlocked)
        val result = source { throw thrown }.load(refresh()) as LoadResult.Error
        assertTrue(result.throwable === thrown)
    }
}
