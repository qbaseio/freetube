package io.qbase.freetube.download.storage

import io.qbase.freetube.data.db.DownloadEntity
import io.qbase.freetube.data.prefs.PlaylistSort
import io.qbase.freetube.download.DownloadKind
import io.qbase.freetube.download.DownloadStatus
import java.net.URLDecoder

/*
 * Download playlists (DESIGN.md §6.8): each playlist is a folder directly inside the granted download folder,
 * and files directly in that folder form "Unsorted". Everything in this file is pure: the scan comes in as
 * plain data, and [mergeScan] joins it with the downloads table.
 */

/** A media file found by a scan. [documentId] is the documents provider's id; [uri] its document Uri in the tree. */
data class ScannedFile(
    val documentId: String,
    val uri: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val lastModified: Long,
    /** The provider can move it to another folder itself (`FLAG_SUPPORTS_MOVE`). */
    val canMove: Boolean = false,
)

/** A playlist folder, or Unsorted ([name] null: the granted folder itself). */
data class ScannedFolder(val name: String?, val documentId: String, val uri: String, val files: List<ScannedFile>)

/** The granted folder as one scan saw it. */
data class FolderScan(val rootDocumentId: String, val unsorted: ScannedFolder, val playlists: List<ScannedFolder>)

/** A file in a download playlist, with the metadata of the download that made it when there is one. */
data class DownloadItem(
    val file: ScannedFile,
    /** The playlist folder's name; null for Unsorted. */
    val playlist: String?,
    val videoId: String?,
    val title: String,
    val channel: String?,
    val thumbnailUrl: String?,
    val durationMs: Long?,
    val isVideo: Boolean,
    /** The `downloads` row this file came from, if any. */
    val downloadId: Long?,
)

data class DownloadPlaylist(
    /** Folder name; null for Unsorted. */
    val name: String?,
    val documentId: String,
    val uri: String,
    val items: List<DownloadItem>,
) {
    val totalBytes: Long get() = items.sumOf { it.file.size }
    val cover: String? get() = items.firstNotNullOfOrNull { it.thumbnailUrl }
}

/** A completed row whose file was found somewhere else than its stored Uri says. */
data class MovedFile(val downloadId: Long, val uri: String, val name: String, val size: Long)

data class MergeResult(
    /** Playlists by name, Unsorted last (only when it has files). */
    val playlists: List<DownloadPlaylist>,
    /** Rows to point at their file's new place. */
    val moved: List<MovedFile>,
    /** Completed rows whose file was in a scanned folder and is gone: deleted outside the app. */
    val gone: List<Long>,
    /** Completed rows outside the scanned folders, e.g. under an earlier download folder. */
    val elsewhere: List<DownloadEntity>,
)

/**
 * Joins a scan with the `downloads` table. Files match their completed row by document id first, then by the
 * video id in the file name (preferring the same folder and extension), so renames and moves made outside the
 * app are followed. Rows not in progress are ignored.
 */
fun mergeScan(scan: FolderScan, rows: List<DownloadEntity>, sort: PlaylistSort): MergeResult {
    val completed = rows.filter { it.status == DownloadStatus.COMPLETED && it.outputUri != null }
    val rowDocIds = completed.associateBy { documentIdOf(it.outputUri!!) }
    val unmatched = completed.toMutableSet()
    val folders = scan.playlists + scan.unsorted

    // Pass 1: the file is where the row says.
    val matches = mutableMapOf<String, DownloadEntity>()
    for (folder in folders) for (file in folder.files) {
        val row = rowDocIds[file.documentId] ?: continue
        matches[file.documentId] = row
        unmatched -= row
    }
    // Pass 2: the file moved or was renamed; find its row by video id. The same video can be in several files
    // (other qualities, other playlists), so every pair is scored and the best pairs are taken first.
    val moved = mutableListOf<MovedFile>()
    val candidates = buildList {
        for (folder in folders) for (file in folder.files) {
            if (file.documentId in matches) continue
            val id = DownloadFileNames.videoId(file.name) ?: continue
            for (row in unmatched) if (row.videoId == id) add(Triple(file, row, matchScore(file, folder, row)))
        }
    }.sortedByDescending { it.third }
    for ((file, row, _) in candidates) {
        if (file.documentId in matches || row !in unmatched) continue
        matches[file.documentId] = row
        unmatched -= row
        moved += MovedFile(row.id, file.uri, file.name, file.size)
    }

    val scanned = folders.map { it.documentId }.toSet()
    val (gone, elsewhere) = unmatched.partition { row ->
        documentIdOf(row.outputUri!!)?.let { parentOf(it) in scanned } == true
    }

    val order = itemOrder(sort)
    fun playlist(folder: ScannedFolder) = DownloadPlaylist(
        name = folder.name,
        documentId = folder.documentId,
        uri = folder.uri,
        items = folder.files.map { item(it, folder.name, matches[it.documentId]) }.sortedWith(order),
    )
    val named = scan.playlists.sortedWith(compareBy(NaturalOrder) { it.name.orEmpty() }).map(::playlist)
    val unsorted = playlist(scan.unsorted).takeIf { it.items.isNotEmpty() }
    return MergeResult(
        playlists = named + listOfNotNull(unsorted),
        moved = moved,
        gone = gone.map { it.id },
        elsewhere = elsewhere.sortedByDescending { it.createdAt },
    )
}

/** How likely [file] is [row]'s file: its name kept (a folder renamed or moved), then its extension, then its folder. */
private fun matchScore(file: ScannedFile, folder: ScannedFolder, row: DownloadEntity): Int {
    val name = row.outputName
    val stored = row.outputUri?.let(::documentIdOf)
    return (if (name != null && name == file.name) 4 else 0) +
        (if (name != null && name.substringAfterLast('.').equals(file.name.substringAfterLast('.'), ignoreCase = true)) 2 else 0) +
        (if (stored != null && parentOf(stored) == folder.documentId) 1 else 0)
}

private fun item(file: ScannedFile, playlist: String?, row: DownloadEntity?): DownloadItem {
    val videoId = row?.videoId ?: DownloadFileNames.videoId(file.name)
    return DownloadItem(
        file = file,
        playlist = playlist,
        videoId = videoId,
        title = row?.title ?: DownloadFileNames.displayTitle(file.name),
        channel = row?.channel,
        thumbnailUrl = row?.thumbnailUrl ?: videoId?.let(::youtubeThumbnail),
        durationMs = row?.durationMs,
        isVideo = row?.kind?.let { it == DownloadKind.VIDEO } ?: file.mimeType.startsWith("video/"),
        downloadId = row?.id,
    )
}

private fun itemOrder(sort: PlaylistSort): Comparator<DownloadItem> = when (sort) {
    PlaylistSort.NAME -> compareBy(NaturalOrder) { it.file.name }
    PlaylistSort.NEWEST -> compareByDescending<DownloadItem> { it.file.lastModified }.thenBy(NaturalOrder) { it.file.name }
}

/** YouTube's thumbnail for a video id, for files that have no download row. */
fun youtubeThumbnail(videoId: String) = "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"

/** Media files a playlist lists; other files in its folder are ignored. */
fun isMediaFile(mimeType: String): Boolean = mimeType.startsWith("video/") || mimeType.startsWith("audio/")

/**
 * The document id in a tree document Uri (`content://<authority>/tree/<tree id>/document/<document id>`),
 * decoded; null for other Uris.
 */
fun documentIdOf(uri: String): String? {
    val encoded = uri.substringAfterLast("/document/", "").ifEmpty { return null }
    return runCatching { URLDecoder.decode(encoded, Charsets.UTF_8) }.getOrNull()
}

/**
 * The parent of a path-like document id (`primary:Download/FreeTube/x.mp4` → `primary:Download/FreeTube`), as
 * the external storage provider makes them; null if the id has no path. Opaque ids of other providers never
 * equal a scanned folder's id, so their rows count as elsewhere, never as gone.
 */
fun parentOf(documentId: String): String? = documentId.substringBeforeLast('/', "").ifEmpty { null }

/**
 * Compares names as people read them: digit runs as numbers ("#2" before "#10"), letters ignoring case.
 * Ties fall back to plain comparison, so the order is total.
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca in DIGITS && cb in DIGITS) {
                val endA = digitsEnd(a, i)
                val endB = digitsEnd(b, j)
                val numA = a.substring(i, endA).trimStart('0')
                val numB = b.substring(j, endB).trimStart('0')
                if (numA.length != numB.length) return numA.length - numB.length
                numA.compareTo(numB).let { if (it != 0) return it }
                i = endA
                j = endB
            } else {
                val diff = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (diff != 0) return diff
                i++
                j++
            }
        }
        val lengthDiff = (a.length - i) - (b.length - j)
        return if (lengthDiff != 0) lengthDiff else a.compareTo(b)
    }

    private val DIGITS = '0'..'9'

    private fun digitsEnd(s: String, from: Int): Int {
        var k = from
        while (k < s.length && s[k] in DIGITS) k++
        return k
    }
}

/**
 * The playlists the download sheet offers (DESIGN.md §6.8): the folders found, plus the names unfinished downloads
 * will create on export. Distinct ignoring case, in natural order.
 */
fun saveToChoices(playlists: List<DownloadPlaylist>, rows: List<DownloadEntity>): List<String> {
    val names = playlists.mapNotNull { it.name } +
        rows.filter { it.status != DownloadStatus.COMPLETED }.mapNotNull { it.playlist }
    return names.distinctBy { it.lowercase() }.sortedWith(NaturalOrder)
}

/** The sheet's default: the playlist used last if it is still offered, else none (Unsorted). */
fun defaultSaveTo(last: String?, choices: List<String>): String? =
    last?.let { choices.firstOrNull { it.equals(last, ignoreCase = true) } }

/** Whether [playlist] (null: Unsorted) already holds a file of [videoId]. */
fun alreadyInPlaylist(playlists: List<DownloadPlaylist>, playlist: String?, videoId: String): Boolean =
    playlists.firstOrNull { if (playlist == null) it.name == null else it.name.equals(playlist, ignoreCase = true) }
        ?.items?.any { it.videoId == videoId } == true

/** The documents provider of shared storage, which serves `Download/`. */
const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/** The only download folder (DESIGN.md §6.7): `Download/FreeTube` on the device's main storage. */
const val FREETUBE_FOLDER_ID = "primary:Download/FreeTube"

/** Whether a picked tree is `Download/FreeTube` on main storage; any other folder, SD cards included, is refused. */
fun isFreeTubeFolder(authority: String?, treeDocumentId: String?): Boolean =
    authority == EXTERNAL_STORAGE_AUTHORITY &&
        treeDocumentId?.trimEnd('/')?.equals(FREETUBE_FOLDER_ID, ignoreCase = true) == true

/**
 * Whether [uri] is the granted tree [grantedTree] or a document reached through it (`<tree>/document/<id>`).
 * A bare prefix match would also take a sibling tree such as `…FreeTube` + `Evil` (DESIGN.md §6.7).
 */
fun isUnderGrantedTree(uri: String, grantedTree: String): Boolean {
    val tree = grantedTree.trimEnd('/')
    return uri == tree || uri.startsWith("$tree/")
}

/**
 * The playlist a download is exported into. Every download goes into a playlist (DESIGN.md §6.8); a row queued
 * before M10 without one goes into "Video" or "Audio", the playlists M9 made of the old layout.
 */
fun exportPlaylist(row: DownloadEntity): String =
    row.playlist ?: if (row.kind == DownloadKind.VIDEO) "Video" else "Audio"

/** Whether unfinished downloads still target [playlist] (case ignored), which keeps it from being deleted. */
fun hasUnfinishedDownloads(rows: List<DownloadEntity>, playlist: String): Boolean =
    rows.any { it.status != DownloadStatus.COMPLETED && exportPlaylist(it).equals(playlist, ignoreCase = true) }

/**
 * The [videoIds] a playlist batch skips (DESIGN.md §6.2): those [playlist] already holds a file of, or that an
 * unfinished download will put there.
 */
fun alreadyInOrQueued(
    playlists: List<DownloadPlaylist>,
    rows: List<DownloadEntity>,
    playlist: String?,
    videoIds: Collection<String>,
): Set<String> {
    playlist ?: return emptySet()
    val queued = rows.filter { it.status != DownloadStatus.COMPLETED && it.playlist.equals(playlist, ignoreCase = true) }
        .mapTo(HashSet()) { it.videoId }
    return videoIds.filter { it in queued || alreadyInPlaylist(playlists, playlist, it) }.toSet()
}
