package io.qbase.freetube.download

import io.qbase.freetube.data.db.DownloadEntity

private val UNFINISHED = setOf(
    DownloadStatus.QUEUED,
    DownloadStatus.WAITING_FOR_NETWORK,
    DownloadStatus.RESOLVING,
    DownloadStatus.DOWNLOADING,
    DownloadStatus.PROCESSING,
)

/**
 * Unfinished downloads without a job, e.g. after a force-stop, which cancels an app's jobs (DESIGN.md §6.5): nothing
 * would ever continue them. Lowest id first, the order they were queued in. Paused and failed ones wait for the user.
 */
fun strandedDownloads(downloads: List<DownloadEntity>, scheduledIds: Set<Long>): List<Long> =
    downloads.filter { it.status in UNFINISHED && it.id !in scheduledIds }.map { it.id }.sorted()
