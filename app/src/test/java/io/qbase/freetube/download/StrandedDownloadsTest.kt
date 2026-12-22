package io.qbase.freetube.download

import io.qbase.freetube.data.db.DownloadEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class StrandedDownloadsTest {
    private fun row(id: Long, status: DownloadStatus) = DownloadEntity(
        id = id, videoId = "v$id", title = "t", channel = "c", thumbnailUrl = null, durationMs = null,
        kind = DownloadKind.VIDEO, specJson = "{}", status = status, createdAt = 0, updatedAt = 0,
    )

    @Test
    fun `every unfinished status without a job is stranded, the user's and final ones aren't`() {
        val rows = DownloadStatus.entries.mapIndexed { i, status -> row(i + 1L, status) }
        val stranded = strandedDownloads(rows, emptySet()).map { id -> rows.first { it.id == id }.status }.toSet()
        val left = setOf(DownloadStatus.PAUSED, DownloadStatus.COMPLETED, DownloadStatus.FAILED, DownloadStatus.CANCELED)
        assertEquals(DownloadStatus.entries.toSet() - left, stranded)
    }

    @Test
    fun `downloads with a job are left alone, the rest come in queue order`() {
        val rows = listOf(3L, 2L, 1L).map { row(it, DownloadStatus.DOWNLOADING) }
        assertEquals(listOf(1L, 3L), strandedDownloads(rows, setOf(2)))
    }
}
