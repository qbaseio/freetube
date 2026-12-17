package io.qbase.freetube.download.storage

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.core.logging.appLog
import io.qbase.freetube.core.util.IoDispatcher
import io.qbase.freetube.data.db.DownloadDao
import io.qbase.freetube.data.db.DownloadEntity
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.download.DownloadStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.logging.Level
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/** What the Downloads tab shows of the download folder (DESIGN.md §6.8). */
data class LibraryState(
    /** False until the first scan finished. */
    val loaded: Boolean = false,
    /** A folder is set and usable. Otherwise [playlists] is empty and [elsewhere] holds every finished download. */
    val folderUsable: Boolean = true,
    val playlists: List<DownloadPlaylist> = emptyList(),
    /** Finished downloads outside the current folder that can still be played (an earlier folder). */
    val elsewhere: List<DownloadEntity> = emptyList(),
)

enum class ChangeResult { DONE, INVALID_NAME, NAME_TAKEN, FOLDER_UNUSABLE, FAILED, HAS_DOWNLOADS }

/**
 * The download playlists: scans the granted folder, merges the scan with the downloads table, and makes the
 * changes the user asks for (create, rename, delete, move). The folder is the source of truth (DESIGN.md §6.8).
 * One scan or change runs at a time.
 */
@Singleton
class DownloadLibrary @Inject constructor(
    @ApplicationContext private val context: Context,
    private val folder: DownloadFolder,
    private val dao: DownloadDao,
    private val settings: SettingsRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val lock = Mutex()

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    /** A change is running; the UI blocks other changes meanwhile. */
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Scans the folder again and brings the downloads table in line with it. */
    suspend fun refresh() = lock.withLock { scanLocked() }

    /** Creates an empty playlist folder; an existing folder of that name (any case) is reused. */
    suspend fun createPlaylist(typed: String): ChangeResult {
        val name = DownloadFileNames.folderName(typed) ?: return ChangeResult.INVALID_NAME
        return change { tree ->
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            folder.folderLock.withLock {
                val exists = resolver.documentChildren(tree, rootId).any { it.isDirectory && it.name.equals(name, ignoreCase = true) }
                if (!exists) {
                    DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, rootId), Document.MIME_TYPE_DIR, name)
                        ?: return@change ChangeResult.FAILED
                }
            }
            ChangeResult.DONE
        }
    }

    suspend fun renamePlaylist(playlist: DownloadPlaylist, typed: String): ChangeResult {
        val old = playlist.name ?: return ChangeResult.FAILED // Unsorted can't be renamed
        val name = DownloadFileNames.folderName(typed) ?: return ChangeResult.INVALID_NAME
        if (name == old) return ChangeResult.DONE
        return change { tree ->
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            folder.folderLock.withLock {
                val taken = resolver.documentChildren(tree, rootId)
                    .any { it.isDirectory && it.documentId != playlist.documentId && it.name.equals(name, ignoreCase = true) }
                if (taken) return@change ChangeResult.NAME_TAKEN
                DocumentsContract.renameDocument(resolver, playlist.uri.toUri(), name) ?: return@change ChangeResult.FAILED
                dao.retargetPlaylist(old, name)
            }
            settings.update { s -> if (s.downloadLastPlaylist.equals(old, ignoreCase = true)) s.copy(downloadLastPlaylist = name) else s }
            ChangeResult.DONE
        }
    }

    /**
     * Deletes the folder with its files. Refused while unfinished downloads target it: every download goes into
     * a playlist, so they would have nowhere to go (DESIGN.md §6.8).
     */
    suspend fun deletePlaylist(playlist: DownloadPlaylist): ChangeResult {
        val old = playlist.name ?: return ChangeResult.FAILED // Unsorted can't be deleted
        return change {
            folder.folderLock.withLock {
                if (hasUnfinishedDownloads(dao.all(), old)) return@change ChangeResult.HAS_DOWNLOADS
                if (!DocumentsContract.deleteDocument(resolver, playlist.uri.toUri())) return@change ChangeResult.FAILED
            }
            // The folder is gone from the scan, so the merge can't tell its rows were deleted: remove them here.
            dao.deleteAll(playlist.items.mapNotNull { it.downloadId })
            settings.update { s -> if (s.downloadLastPlaylist.equals(old, ignoreCase = true)) s.copy(downloadLastPlaylist = null) else s }
            ChangeResult.DONE
        }
    }

    /** Moves [item] into the playlist [to], creating its folder if needed. Nothing moves into Unsorted (DESIGN.md §6.8). */
    suspend fun move(item: DownloadItem, to: String): ChangeResult {
        val target = DownloadFileNames.folderName(to) ?: return ChangeResult.INVALID_NAME
        if (target.equals(item.playlist, ignoreCase = true)) return ChangeResult.DONE
        return change { tree ->
            val source = _state.value.playlists.firstOrNull { p -> p.items.any { it.file.documentId == item.file.documentId } }
                ?: return@change ChangeResult.FAILED
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            val targetId = folder.folderLock.withLock {
                resolver.documentChildren(tree, rootId).firstOrNull { it.isDirectory && it.name.equals(target, ignoreCase = true) }?.documentId
                    ?: DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, rootId), Document.MIME_TYPE_DIR, target)
                        ?.let(DocumentsContract::getDocumentId)
                    ?: return@change ChangeResult.FAILED
            }
            val targetUri = DocumentsContract.buildDocumentUriUsingTree(tree, targetId)
            val fileUri = item.file.uri.toUri()
            val moved = item.file.canMove &&
                runCatching { DocumentsContract.moveDocument(resolver, fileUri, source.uri.toUri(), targetUri) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull() != null
            if (!moved && !copyThenDelete(fileUri, targetUri, item.file)) return@change ChangeResult.FAILED
            // The next scan finds the file in its new folder and points the row at it (by video id).
            ChangeResult.DONE
        }
    }

    /** Deletes the file and its download row. */
    suspend fun delete(item: DownloadItem): ChangeResult = change {
        if (!DocumentsContract.deleteDocument(resolver, item.file.uri.toUri())) return@change ChangeResult.FAILED
        item.downloadId?.let { dao.delete(it) }
        ChangeResult.DONE
    }

    /** Runs a change under the lock, then rescans. [block] gets the usable tree Uri. */
    private suspend fun change(block: suspend (Uri) -> ChangeResult): ChangeResult = lock.withLock {
        _busy.value = true
        try {
            val tree = folder.treeUri()?.takeIf { folder.isUsable() } ?: return@withLock ChangeResult.FOLDER_UNUSABLE
            val result = try {
                withContext(io) { block(tree) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                appLog.log(Level.WARNING, "Download playlist change refused", e)
                ChangeResult.FOLDER_UNUSABLE
            } catch (e: Exception) {
                appLog.log(Level.WARNING, "Download playlist change failed", e)
                ChangeResult.FAILED
            }
            scanLocked()
            result
        } finally {
            _busy.value = false
        }
    }

    private suspend fun scanLocked() {
        val rows = dao.all()
        val tree = folder.treeUri()
        if (tree == null || !folder.isUsable()) {
            _state.value = LibraryState(loaded = true, folderUsable = false, elsewhere = finished(rows))
            return
        }
        val sort = settings.settings.first().downloadPlaylistSort
        val result = try {
            withContext(io) { mergeScan(scan(tree), rows, sort) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Typically the grant went away mid-scan. Change nothing in the table on a partial view.
            appLog.log(Level.WARNING, "Scanning the download folder failed", e)
            _state.value = LibraryState(loaded = true, folderUsable = folder.isUsable(), elsewhere = finished(rows))
            return
        }
        result.moved.forEach { dao.setOutput(it.downloadId, it.uri, it.name, it.size) }
        if (result.gone.isNotEmpty()) {
            appLog.info("Download folder scan: ${result.gone.size} finished files were deleted outside the app")
            dao.deleteAll(result.gone)
        }
        // Earlier folders: list only what can still be played.
        val elsewhere = withContext(io) {
            result.elsewhere.filter { row ->
                val uri = row.outputUri!!.toUri()
                folder.isInGrantedFolder(uri) && folder.exists(uri)
            }
        }
        _state.value = LibraryState(loaded = true, folderUsable = true, playlists = result.playlists, elsewhere = elsewhere)
    }

    private fun finished(rows: List<DownloadEntity>) =
        rows.filter { it.status == DownloadStatus.COMPLETED && it.outputUri != null }.sortedByDescending { it.createdAt }

    /** One query for the folder, one per playlist folder. Hidden folders (".thumbnails") are skipped. */
    private fun scan(tree: Uri): FolderScan {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val children = resolver.documentChildren(tree, rootId)
        fun files(list: List<DocumentChild>) = list.filter { !it.isDirectory && isMediaFile(it.mimeType) }.map {
            ScannedFile(
                documentId = it.documentId,
                uri = DocumentsContract.buildDocumentUriUsingTree(tree, it.documentId).toString(),
                name = it.name,
                mimeType = it.mimeType,
                size = it.size,
                lastModified = it.lastModified,
                canMove = it.flags and Document.FLAG_SUPPORTS_MOVE != 0,
            )
        }
        val playlists = children.filter { it.isDirectory && !it.name.startsWith('.') }.map { dir ->
            ScannedFolder(
                name = dir.name,
                documentId = dir.documentId,
                uri = DocumentsContract.buildDocumentUriUsingTree(tree, dir.documentId).toString(),
                files = files(resolver.documentChildren(tree, dir.documentId)),
            )
        }
        val root = ScannedFolder(null, rootId, DocumentsContract.buildDocumentUriUsingTree(tree, rootId).toString(), files(children))
        return FolderScan(rootId, root, playlists)
    }

    /** For providers that can't move: copy into [targetFolder], then delete the original. No half copy is left behind. */
    private fun copyThenDelete(source: Uri, targetFolder: Uri, file: ScannedFile): Boolean {
        val copy = DocumentsContract.createDocument(resolver, targetFolder, file.mimeType, file.name) ?: return false
        return try {
            val input = resolver.openInputStream(source) ?: error("cannot read $source")
            val output = resolver.openOutputStream(copy, "w") ?: error("cannot write $copy")
            input.use { i -> output.use { o -> i.copyTo(o, COPY_BUFFER) } }
            // The original can't go: keep it and drop the copy, so the file isn't listed twice.
            DocumentsContract.deleteDocument(resolver, source) || run { DocumentsContract.deleteDocument(resolver, copy); false }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, copy) }
            throw e
        }
    }

    private companion object {
        const val COPY_BUFFER = 256 * 1024
    }
}
