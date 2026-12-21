package io.qbase.freetube.download.storage

import io.qbase.freetube.data.db.DownloadEntity
import io.qbase.freetube.data.prefs.PlaylistSort
import io.qbase.freetube.download.DownloadKind
import io.qbase.freetube.download.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadPlaylistsTest {
    private val root = "primary:Download/FreeTube"
    private val tree = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FFreeTube"

    private fun uri(docId: String) = "$tree/document/" + docId.replace(":", "%3A").replace("/", "%2F").replace(" ", "%20")

    private fun file(folder: String?, name: String, modified: Long = 0, mime: String = "audio/mp4"): ScannedFile {
        val id = if (folder == null) "$root/$name" else "$root/$folder/$name"
        return ScannedFile(id, uri(id), name, mime, size = 100, lastModified = modified)
    }

    private fun folder(name: String?, vararg files: ScannedFile): ScannedFolder {
        val id = if (name == null) root else "$root/$name"
        return ScannedFolder(name, id, uri(id), files.toList())
    }

    private fun scan(unsorted: ScannedFolder = folder(null), vararg playlists: ScannedFolder) = FolderScan(root, unsorted, playlists.toList())

    private fun row(
        id: Long,
        videoId: String,
        outputUri: String?,
        status: DownloadStatus = DownloadStatus.COMPLETED,
        playlist: String? = null,
        name: String? = outputUri?.let { documentIdOf(it)?.substringAfterLast('/') },
    ) = DownloadEntity(
        id = id, videoId = videoId, title = "Title $id", channel = "Chan", thumbnailUrl = "thumb$id", durationMs = 60_000,
        kind = DownloadKind.AUDIO, specJson = "{}", status = status, outputUri = outputUri, outputName = name,
        createdAt = id, updatedAt = id, playlist = playlist,
    )

    @Test
    fun `files match their rows by document id and carry their metadata`() {
        val f = file("Book", "#1 [AAAAAAAAAAA].m4a")
        val result = mergeScan(scan(folder(null), folder("Book", f)), listOf(row(1, "AAAAAAAAAAA", f.uri)), PlaylistSort.NAME)

        val item = result.playlists.single().items.single()
        assertEquals("Book", item.playlist)
        assertEquals(1L, item.downloadId)
        assertEquals("Title 1", item.title)
        assertEquals("thumb1", item.thumbnailUrl)
        assertTrue(result.moved.isEmpty() && result.gone.isEmpty() && result.elsewhere.isEmpty())
    }

    @Test
    fun `a file moved or renamed outside the app is matched by its video id`() {
        val old = file("Book", "#1 [AAAAAAAAAAA].m4a").uri
        val moved = file("Other", "renamed [AAAAAAAAAAA] (1).m4a")
        val result = mergeScan(scan(folder(null), folder("Book"), folder("Other", moved)), listOf(row(1, "AAAAAAAAAAA", old)), PlaylistSort.NAME)

        assertEquals(listOf(MovedFile(1, moved.uri, moved.name, 100)), result.moved)
        assertEquals(1L, result.playlists.first { it.name == "Other" }.items.single().downloadId)
        assertTrue(result.gone.isEmpty())
    }

    @Test
    fun `the same video in two qualities matches the row of the same extension`() {
        val m4a = file("Book", "x [AAAAAAAAAAA].m4a")
        val mp3 = file("Book", "x [AAAAAAAAAAA].mp3")
        val rows = listOf(
            row(1, "AAAAAAAAAAA", uri("$root/Book/gone1.m4a"), name = "x [AAAAAAAAAAA].m4a"),
            row(2, "AAAAAAAAAAA", uri("$root/Book/gone2.mp3"), name = "x [AAAAAAAAAAA].mp3"),
        )
        val result = mergeScan(scan(folder(null), folder("Book", m4a, mp3)), rows, PlaylistSort.NAME)
        assertEquals(setOf(MovedFile(1, m4a.uri, m4a.name, 100), MovedFile(2, mp3.uri, mp3.name, 100)), result.moved.toSet())
    }

    @Test
    fun `after a playlist rename the row finds its own file, not another copy of the video met first`() {
        // "Zoo clips" was renamed to "Zoo"; "Video" (scanned first) holds the same video as MP4.
        val row = row(1, "jNQXAC9IVRw", uri("$root/Zoo clips/Me at the zoo [jNQXAC9IVRw].mp3"))
        val mp4 = file("Video", "Me at the zoo [jNQXAC9IVRw].mp4", mime = "video/mp4")
        val mp4Copy = file("Video", "Me at the zoo [jNQXAC9IVRw] (1).mp4", mime = "video/mp4")
        val mp3 = file("Zoo", "Me at the zoo [jNQXAC9IVRw].mp3")
        val result = mergeScan(scan(folder(null), folder("Video", mp4, mp4Copy), folder("Zoo", mp3)), listOf(row), PlaylistSort.NAME)

        assertEquals(listOf(MovedFile(1, mp3.uri, mp3.name, 100)), result.moved)
        assertNull(result.playlists.first { it.name == "Video" }.items.firstNotNullOfOrNull { it.downloadId })
    }

    @Test
    fun `a file deleted from a scanned folder removes its row, an earlier folder's row is kept`() {
        val rows = listOf(
            row(1, "AAAAAAAAAAA", uri("$root/Book/deleted [AAAAAAAAAAA].m4a")),
            row(2, "BBBBBBBBBBB", "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fold.m4a"),
            // Two levels down: outside what the scan covers, so not known to be deleted.
            row(3, "CCCCCCCCCCC", uri("$root/Book/Deep/x.m4a")),
        )
        val result = mergeScan(scan(folder(null), folder("Book")), rows, PlaylistSort.NAME)
        assertEquals(listOf(1L), result.gone)
        assertEquals(listOf(3L, 2L), result.elsewhere.map { it.id })
    }

    @Test
    fun `rows still downloading are left alone`() {
        val result = mergeScan(scan(), listOf(row(1, "AAAAAAAAAAA", null, status = DownloadStatus.DOWNLOADING)), PlaylistSort.NAME)
        assertTrue(result.gone.isEmpty() && result.elsewhere.isEmpty() && result.moved.isEmpty())
    }

    @Test
    fun `files without a row show their name, the id's thumbnail, or nothing`() {
        val withId = file("Mix", "Song [AAAAAAAAAAA].mp3")
        val plain = file("Mix", "holiday.mp4", mime = "video/mp4")
        val items = mergeScan(scan(folder(null), folder("Mix", withId, plain)), emptyList(), PlaylistSort.NAME).playlists.single().items

        val song = items.first { it.file == withId }
        assertEquals("Song", song.title)
        assertEquals("AAAAAAAAAAA", song.videoId)
        assertEquals(youtubeThumbnail("AAAAAAAAAAA"), song.thumbnailUrl)
        assertFalse(song.isVideo)
        val video = items.first { it.file == plain }
        assertEquals("holiday", video.title)
        assertNull(video.videoId)
        assertNull(video.thumbnailUrl)
        assertTrue(video.isVideo)
    }

    @Test
    fun `playlists are in natural order with Unsorted last, only when it has files`() {
        val names = { s: FolderScan -> mergeScan(s, emptyList(), PlaylistSort.NAME).playlists.map { it.name } }
        assertEquals(listOf("Part 2", "part 10", "Video"), names(scan(folder(null), folder("Video"), folder("part 10"), folder("Part 2"))))
        assertEquals(listOf("A", null), names(scan(folder(null, file(null, "x.mp3")), folder("A"))))
    }

    @Test
    fun `items sort by name naturally or newest first`() {
        val files = arrayOf(file("B", "#10 x.m4a", modified = 3), file("B", "#2 x.m4a", modified = 1), file("B", "#1 x.m4a", modified = 2))
        val byName = mergeScan(scan(folder(null), folder("B", *files)), emptyList(), PlaylistSort.NAME).playlists.single().items
        assertEquals(listOf("#1 x.m4a", "#2 x.m4a", "#10 x.m4a"), byName.map { it.file.name })
        val newest = mergeScan(scan(folder(null), folder("B", *files)), emptyList(), PlaylistSort.NEWEST).playlists.single().items
        assertEquals(listOf("#10 x.m4a", "#1 x.m4a", "#2 x.m4a"), newest.map { it.file.name })
    }

    @Test
    fun `natural order compares numbers as numbers and ignores case`() {
        val sorted = listOf("ep10", "Ep9", "ep009b", "ep1", "EP01", "ep").sortedWith(NaturalOrder)
        assertEquals(listOf("ep", "EP01", "ep1", "Ep9", "ep009b", "ep10"), sorted)
        assertTrue(NaturalOrder.compare("a", "A") != 0) // total order: ties fall back to plain comparison
        assertTrue(NaturalOrder.compare("99999999999999999999 x", "100000000000000000000 x") < 0) // beyond Long
    }

    @Test
    fun `document ids are read from tree document uris`() {
        assertEquals("$root/Book/a b.m4a", documentIdOf(uri("$root/Book/a b.m4a")))
        assertNull(documentIdOf("content://media/external/audio/1"))
        assertEquals("$root/Book", parentOf("$root/Book/x.m4a"))
        assertNull(parentOf("opaque-id-42"))
    }

    @Test
    fun `the sheet offers folders and the playlists pending downloads will create`() {
        val playlists = mergeScan(scan(folder(null, file(null, "x.mp3")), folder("Book"), folder("Mix")), emptyList(), PlaylistSort.NAME).playlists
        val rows = listOf(
            row(1, "AAAAAAAAAAA", null, status = DownloadStatus.QUEUED, playlist = "New one"),
            row(2, "BBBBBBBBBBB", null, status = DownloadStatus.PAUSED, playlist = "book"),
            row(3, "CCCCCCCCCCC", uri("$root/x.m4a"), playlist = "Finished"),
        )
        val choices = saveToChoices(playlists, rows)
        assertEquals(listOf("Book", "Mix", "New one"), choices)
        assertEquals("Book", defaultSaveTo("BOOK", choices))
        assertNull(defaultSaveTo("Deleted", choices))
        assertNull(defaultSaveTo(null, choices))
    }

    @Test
    fun `already in playlist looks at the chosen playlist only`() {
        val f = file("Book", "x [AAAAAAAAAAA].m4a")
        val loose = file(null, "y [BBBBBBBBBBB].m4a")
        val playlists = mergeScan(scan(folder(null, loose), folder("Book", f)), emptyList(), PlaylistSort.NAME).playlists
        assertTrue(alreadyInPlaylist(playlists, "book", "AAAAAAAAAAA"))
        assertFalse(alreadyInPlaylist(playlists, null, "AAAAAAAAAAA"))
        assertTrue(alreadyInPlaylist(playlists, null, "BBBBBBBBBBB"))
    }

    @Test
    fun `a batch skips videos already in the playlist or on their way there`() {
        val f = file("Book", "x [AAAAAAAAAAA].m4a")
        val playlists = mergeScan(scan(folder(null), folder("Book", f)), emptyList(), PlaylistSort.NAME).playlists
        val rows = listOf(
            row(1, "BBBBBBBBBBB", null, DownloadStatus.QUEUED, playlist = "BOOK"),
            row(2, "CCCCCCCCCCC", null, DownloadStatus.PAUSED, playlist = "Other"),
        )
        val ids = listOf("AAAAAAAAAAA", "BBBBBBBBBBB", "CCCCCCCCCCC", "DDDDDDDDDDD")
        assertEquals(setOf("AAAAAAAAAAA", "BBBBBBBBBBB"), alreadyInOrQueued(playlists, rows, "Book", ids))
        assertEquals(setOf("CCCCCCCCCCC"), alreadyInOrQueued(playlists, rows, "other", ids))
        // No playlist chosen yet: nothing to compare with.
        assertEquals(emptySet<String>(), alreadyInOrQueued(playlists, rows, null, ids))
    }

    @Test
    fun `only Download FreeTube on main storage is accepted`() {
        val authority = EXTERNAL_STORAGE_AUTHORITY
        assertTrue(isFreeTubeFolder(authority, "primary:Download/FreeTube"))
        assertTrue(isFreeTubeFolder(authority, "primary:download/freetube/"))
        assertFalse(isFreeTubeFolder(authority, "primary:Download"))
        assertFalse(isFreeTubeFolder(authority, "primary:Download/FreeTube/Book"))
        assertFalse(isFreeTubeFolder(authority, "primary:Download/Kiem-chuc-dai-hoang"))
        assertFalse(isFreeTubeFolder(authority, "primary:Music/FreeTube"))
        assertFalse(isFreeTubeFolder(authority, "1A2B-3C4D:Download/FreeTube")) // an SD card
        assertFalse(isFreeTubeFolder("com.android.providers.downloads.documents", "primary:Download/FreeTube"))
        assertFalse(isFreeTubeFolder(null, null))
    }

    @Test
    fun `only documents under a granted tree count as granted`() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FFreeTube"
        assertTrue(isUnderGrantedTree(tree, tree))
        assertTrue(isUnderGrantedTree("$tree/document/primary%3ADownload%2FFreeTube%2FBook%2Fa.m4a", tree))
        assertTrue(isUnderGrantedTree("$tree/document/x", "$tree/"))
        assertFalse(isUnderGrantedTree("${tree}Evil/document/primary%3ADownload%2FFreeTubeEvil%2Fa.m4a", tree))
        assertFalse(isUnderGrantedTree("content://com.android.externalstorage.documents/tree/primary%3ADownload", tree))
        assertFalse(isUnderGrantedTree("file:///data/user/0/io.qbase.freetube/databases/freetube.db", tree))
    }

    @Test
    fun `every download exports into a playlist, old rows by their kind`() {
        assertEquals("Book", exportPlaylist(row(1, "AAAAAAAAAAA", null, status = DownloadStatus.QUEUED, playlist = "Book")))
        assertEquals("Audio", exportPlaylist(row(2, "AAAAAAAAAAA", null, status = DownloadStatus.QUEUED)))
        assertEquals("Video", exportPlaylist(row(3, "AAAAAAAAAAA", null, status = DownloadStatus.QUEUED).copy(kind = DownloadKind.VIDEO)))
    }

    @Test
    fun `a playlist with unfinished downloads is busy, finished ones don't count`() {
        val rows = listOf(
            row(1, "AAAAAAAAAAA", null, status = DownloadStatus.PAUSED, playlist = "Book"),
            row(2, "BBBBBBBBBBB", uri("$root/Mix/x.m4a"), playlist = "Mix"),
            row(3, "CCCCCCCCCCC", null, status = DownloadStatus.FAILED), // from before M10: goes to "Audio"
        )
        assertTrue(hasUnfinishedDownloads(rows, "book"))
        assertFalse(hasUnfinishedDownloads(rows, "Mix"))
        assertTrue(hasUnfinishedDownloads(rows, "Audio"))
        assertFalse(hasUnfinishedDownloads(rows, "Video"))
    }
}
