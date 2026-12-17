package io.qbase.freetube.download.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

/** A child document as one provider query returns it. */
internal data class DocumentChild(
    val documentId: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val lastModified: Long,
    val flags: Int,
) {
    val isDirectory: Boolean get() = mimeType == Document.MIME_TYPE_DIR
}

private val COLUMNS = arrayOf(
    Document.COLUMN_DOCUMENT_ID,
    Document.COLUMN_DISPLAY_NAME,
    Document.COLUMN_MIME_TYPE,
    Document.COLUMN_SIZE,
    Document.COLUMN_LAST_MODIFIED,
    Document.COLUMN_FLAGS,
)

/**
 * The children of [parentId] inside [tree], in one query that reads only the columns needed
 * (`DocumentFile.listFiles()` runs another query per property of every file, DESIGN.md §6.8).
 * Blocking: call on the IO dispatcher. Throws SecurityException if the grant is gone.
 */
internal fun ContentResolver.documentChildren(tree: Uri, parentId: String): List<DocumentChild> {
    val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
    val cursor = query(uri, COLUMNS, null, null, null) ?: return emptyList()
    return cursor.use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    DocumentChild(
                        documentId = c.getString(0) ?: continue,
                        name = c.getString(1).orEmpty(),
                        mimeType = c.getString(2).orEmpty(),
                        size = if (c.isNull(3)) 0 else c.getLong(3),
                        lastModified = if (c.isNull(4)) 0 else c.getLong(4),
                        flags = if (c.isNull(5)) 0 else c.getInt(5),
                    ),
                )
            }
        }
    }
}
