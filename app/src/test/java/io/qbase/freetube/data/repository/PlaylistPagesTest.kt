package io.qbase.freetube.data.repository

import io.qbase.freetube.core.model.ChannelSummary
import io.qbase.freetube.core.model.ItemPage
import io.qbase.freetube.core.model.ListItem
import io.qbase.freetube.core.model.PageCursor
import io.qbase.freetube.core.model.VideoSummary
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistPagesTest {
    private fun video(id: String) =
        ListItem.Video(VideoSummary(id, id, "c", null, null, 60, null, null, null, isLive = false), "u/$id")

    /** Pages 1.. by number; the last one has no next cursor. Records which pages were fetched. */
    private class Pages(private val pages: List<List<ListItem>>) {
        val fetched = mutableListOf<Int>()

        fun page(index: Int) = ItemPage(pages[index], PageCursor(index + 1).takeIf { index + 1 < pages.size })

        suspend fun fetch(cursor: PageCursor): ItemPage<ListItem> {
            val index = cursor.value as Int
            fetched += index
            return page(index)
        }
    }

    @Test
    fun `follows every page in order until there is no next cursor`() = runTest {
        val pages = Pages(listOf(listOf(video("a"), video("b")), listOf(video("c")), listOf(video("d"))))
        val videos = collectPlaylistVideos(pages.page(0), fetch = pages::fetch)
        assertEquals(listOf("a", "b", "c", "d"), videos.map { it.id })
        assertEquals(listOf(1, 2), pages.fetched)
    }

    @Test
    fun `keeps only videos and drops repeated ones`() = runTest {
        val channel = ListItem.Channel(ChannelSummary("c", "C", null, null, null, null, false))
        val pages = Pages(listOf(listOf(video("a"), channel), listOf(video("a"), video("b"))))
        assertEquals(listOf("a", "b"), collectPlaylistVideos(pages.page(0), fetch = pages::fetch).map { it.id })
    }

    @Test
    fun `stops fetching at the limit`() = runTest {
        val pages = Pages(listOf(listOf(video("a"), video("b")), listOf(video("c"), video("d")), listOf(video("e"))))
        val videos = collectPlaylistVideos(pages.page(0), limit = 3, fetch = pages::fetch)
        assertEquals(listOf("a", "b", "c"), videos.map { it.id })
        assertEquals(listOf(1), pages.fetched)
    }
}
