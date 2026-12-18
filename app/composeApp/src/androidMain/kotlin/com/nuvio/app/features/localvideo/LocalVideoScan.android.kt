package com.nuvio.app.features.localvideo

import android.content.ContentResolver
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val columns = arrayOf(
    Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
    Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
)

internal suspend fun VideoFolder.scan(resolver: ContentResolver): VideoScan? = withContext(Dispatchers.IO) {
    val context = currentCoroutineContext()
    val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return@withContext null
    scanVideoTree(rootId, recursive) { id ->
        try {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            resolver.query(childrenUri, columns, null, null, null)?.use { cursor ->
                val files = mutableListOf<FolderEntry>()
                val directories = mutableListOf<Pair<String, String>>()
                while (cursor.moveToNext()) {
                    context.ensureActive()
                    val documentId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2).orEmpty()
                    if (mime == Document.MIME_TYPE_DIR) {
                        directories += documentId to name
                    } else {
                        files += FolderEntry(
                            uri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId).toString(),
                            name = name,
                            mime = mime,
                            size = if (cursor.isNull(3)) null else cursor.getLong(3),
                            modified = cursor.getLong(4),
                        )
                    }
                }
                VideoDirectory(files, directories)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A detached SD card, a deleted folder or a revoked grant can all fail a query.
            null
        }
    }
}
