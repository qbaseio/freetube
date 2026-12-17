package io.qbase.freetube.download.storage

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import io.qbase.freetube.core.util.IoDispatcher
import io.qbase.freetube.data.prefs.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The folder is not set, its grant was revoked, or it was deleted (DESIGN.md §6.7). */
class FolderAccessLostException(message: String) : IOException(message)

data class ExportedFile(val uri: String, val name: String, val size: Long)

/** Copies finished files into the user's download folder. Separate from [DownloadFolder] so the engine can be tested. */
interface DownloadExporter {
    /**
     * Copies [source] into the [playlist] folder (created if missing; null for Unsorted, DESIGN.md §6.8).
     * @throws FolderAccessLostException if the folder can't be used; nothing is left behind in it then.
     */
    suspend fun export(source: File, playlist: String?, displayName: String): ExportedFile
}

/**
 * The download folder the user picked through the system folder picker (Storage Access Framework).
 * The tree Uri is stored in settings; the persisted grant survives reboots and updates.
 */
@Singleton
class DownloadFolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) : DownloadExporter {
    private val resolver: ContentResolver get() = context.contentResolver

    suspend fun treeUri(): Uri? = settings.settings.first().downloadFolderUri?.let(Uri::parse)

    /** True if a folder is set, the app still holds read and write access to it, and it still exists. */
    suspend fun isUsable(): Boolean = withContext(io) { treeUri()?.let(::usableRoot) != null }

    /** Keeps access to [tree] (picked with `OpenDocumentTree`) and makes it the folder for new downloads. */
    suspend fun grant(tree: Uri) = withContext(io) {
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        // Older grants are kept: files exported there earlier stay playable from the Downloads screen.
        settings.update { it.copy(downloadFolderUri = tree.toString()) }
    }

    /** A readable name for the folder, e.g. "Download/FreeTube". */
    suspend fun displayName(): String? = withContext(io) {
        val tree = treeUri() ?: return@withContext null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return@withContext null
        // External storage ids look like "primary:Download/FreeTube".
        docId.substringAfter(':', docId).ifEmpty { DocumentFile.fromTreeUri(context, tree)?.name }
    }

    override suspend fun export(source: File, playlist: String?, displayName: String): ExportedFile = withContext(io) {
        val tree = treeUri() ?: throw FolderAccessLostException("no download folder")
        val root = usableRoot(tree) ?: throw FolderAccessLostException("no access to $tree")
        var created: DocumentFile? = null
        try {
            val dir = if (playlist == null) root else playlistFolder(tree, root, playlist)
            val extension = displayName.substringAfterLast('.', "")
            // The mime type must match the extension, or the provider appends another extension.
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
            val file = dir.createFile(mime, displayName) ?: throw FolderAccessLostException("cannot create $displayName")
            created = file
            val out = resolver.openOutputStream(file.uri, "w") ?: throw FolderAccessLostException("cannot write ${file.uri}")
            out.use { o -> source.inputStream().use { it.copyTo(o, COPY_BUFFER) } }
            ExportedFile(file.uri.toString(), file.name ?: displayName, source.length())
        } catch (e: Exception) {
            created?.let { runCatching { it.delete() } }
            when {
                e is FolderAccessLostException -> throw e
                usableRoot(tree) == null -> throw FolderAccessLostException("lost access during export: ${e.message}")
                e is SecurityException -> throw FolderAccessLostException(e.message ?: "permission denied")
                e is IOException -> throw e
                else -> throw IOException(e)
            }
        }
    }

    /**
     * The folder of [playlist], matched ignoring case (FAT/exFAT are case-insensitive), or a new one. Locked, so
     * two downloads finishing into a new playlist at once don't make "Name" and "Name (1)".
     */
    private suspend fun playlistFolder(tree: Uri, root: DocumentFile, playlist: String): DocumentFile = folderLock.withLock {
        val existing = resolver.documentChildren(tree, DocumentsContract.getTreeDocumentId(tree))
            .firstOrNull { it.isDirectory && it.name.equals(playlist, ignoreCase = true) }
        existing?.let { DocumentFile.fromTreeUri(context, DocumentsContract.buildDocumentUriUsingTree(tree, it.documentId)) }
            ?: root.createDirectory(playlist)
            ?: throw FolderAccessLostException("cannot create $playlist")
    }

    /** Held while playlist folders are looked up and created, by exports and by [DownloadLibrary]. */
    internal val folderLock = Mutex()

    /** Whether [uri] (an exported document) still exists. */
    suspend fun exists(uri: Uri): Boolean = withContext(io) {
        runCatching { DocumentFile.fromSingleUri(context, uri)?.exists() == true }.getOrDefault(false)
    }

    suspend fun delete(uri: Uri): Boolean = withContext(io) {
        runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
    }

    /** Whether the app may read [uri]: it lies inside a folder the user granted. Used before playing a file. */
    fun isInGrantedFolder(uri: Uri): Boolean {
        val text = uri.toString()
        return uri.scheme == ContentResolver.SCHEME_CONTENT &&
            resolver.persistedUriPermissions.any { it.isReadPermission && text.startsWith(it.uri.toString()) }
    }

    internal fun usableRoot(tree: Uri): DocumentFile? {
        val granted = resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission }
        if (!granted) return null
        return runCatching { DocumentFile.fromTreeUri(context, tree) }.getOrNull()?.takeIf { it.exists() && it.canWrite() }
    }

    private companion object {
        const val COPY_BUFFER = 256 * 1024
    }
}
