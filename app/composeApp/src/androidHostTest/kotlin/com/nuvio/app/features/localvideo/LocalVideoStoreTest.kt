package com.nuvio.app.features.localvideo

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LocalVideoStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @BeforeTest
    fun reset() {
        context.getSharedPreferences("swag_local_videos", Context.MODE_PRIVATE).edit().clear().commit()
        LocalVideoStore.initialize(context)
    }

    private val tree = DocumentsContract.buildTreeDocumentUri("swag.test.documents", "movies")

    @Test
    fun folderAndRecursionSurviveRestartAndInvalidReplacement() = runTest {
        Robolectric.setupContentProvider(VideoProvider::class.java, "swag.test.documents")
        LocalVideoStore.select(context, tree)
        val permission = context.contentResolver.persistedUriPermissions.single { it.uri == tree }
        assertTrue(permission.isReadPermission)
        assertFalse(permission.isWritePermission)
        LocalVideoStore.initialize(context)
        assertFalse(checkNotNull(LocalVideoStore.folder.value).recursive)
        LocalVideoStore.includeSubfolders(true)
        LocalVideoStore.initialize(context)
        assertTrue(checkNotNull(LocalVideoStore.folder.value).recursive)
        assertFailsWith<IllegalArgumentException> {
            LocalVideoStore.select(context, Uri.parse("file:///not-a-tree"))
        }
        assertEquals(tree, LocalVideoStore.folder.value?.tree)
        LocalVideoStore.select(context, null)
        LocalVideoStore.initialize(context)
        assertNull(LocalVideoStore.folder.value)
        assertTrue(context.contentResolver.persistedUriPermissions.none { it.uri == tree })
    }

    @Test
    fun readsOnlyTreeDocumentsAndLeavesSharedDownloadPermissionIntact() = runTest {
        val provider = Robolectric.setupContentProvider(VideoProvider::class.java, "swag.test.documents")
        val resolver = context.contentResolver
        LocalVideoStore.select(context, tree)
        val folder = checkNotNull(LocalVideoStore.folder.value)
        val scan = checkNotNull(folder.scan(resolver))
        val film = scan.videos.single()
        assertEquals(DocumentsContract.buildDocumentUriUsingTree(tree, "7").toString(), film.file.uri)
        assertEquals("Movie.bn.srt", film.subtitles.single().name)
        provider.revoked = true
        assertNull(folder.scan(resolver))
        resolver.takePersistableUriPermission(
            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        LocalVideoStore.select(context, null)
        assertTrue(resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission })
    }

    class VideoProvider : ContentProvider() {
        var revoked = false
        override fun onCreate() = true

        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?,
        ): Cursor {
            if (revoked) throw SecurityException()
            check(DocumentsContract.getTreeDocumentId(uri) == "movies")
            val cursor = MatrixCursor(requireNotNull(projection))
            if (uri.lastPathSegment == "children") {
                check(DocumentsContract.getDocumentId(uri) == "movies")
                cursor.addRow(arrayOf<Any>("7", "Movie.mkv", "video/x-matroska", 1000L, 123L))
                cursor.addRow(arrayOf<Any>("8", "Movie.bn.srt", "text/plain", 100L, 123L))
                cursor.addRow(arrayOf<Any>("9", "Poster.jpeg", "image/jpeg", 100L, 123L))
                cursor.addRow(arrayOf<Any>("10", "Camera", Document.MIME_TYPE_DIR, 0L, 123L))
            } else {
                cursor.addRow(arrayOf("Movies", Document.MIME_TYPE_DIR))
            }
            return cursor
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri = error("Unexpected write")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
            error("Unexpected write")
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
            error("Unexpected write")
    }

    @Test
    fun separatesSameNamedFilesProfilesAndReplacedContent() {
        val file = FolderEntry("content://provider/tree/1/document/7", "Private video.mkv", "video/x-matroska", 321, 100)
        val id = file.mediaId()
        assertFalse(id.contains(file.name))
        assertFalse(id.contains("content:"))
        assertNotEquals(id, file.copy(uri = "content://provider/tree/1/document/8").mediaId())
        assertNotEquals(id, file.copy(size = 999L).mediaId())
        saveLocalVideoProgress(1, id, 20_000, 90_000, false)
        LocalVideoStore.initialize(context)
        assertEquals(20_000L to 90_000L, LocalVideoStore.progress(1, id))
        assertEquals(0L to 0L, LocalVideoStore.progress(2, id))
        saveLocalVideoProgress(1, id, 0, 0, false)
        assertEquals(20_000L to 90_000L, LocalVideoStore.progress(1, id))
        saveLocalVideoProgress(1, id, 0, 0, true)
        assertEquals(0L to 0L, LocalVideoStore.progress(1, id))
    }
}
