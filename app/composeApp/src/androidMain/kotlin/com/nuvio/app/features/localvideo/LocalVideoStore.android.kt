package com.nuvio.app.features.localvideo

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest

internal data class VideoFolder(
    val tree: Uri,
    val name: String,
    val recursive: Boolean,
    val ownsGrant: Boolean,
)

internal object LocalVideoStore {
    private lateinit var prefs: SharedPreferences
    private val selection = MutableStateFlow<VideoFolder?>(null)
    val folder = selection.asStateFlow()
    private val changes = Mutex()

    fun initialize(context: Context) {
        prefs = context.getSharedPreferences("swag_local_videos", Context.MODE_PRIVATE)
        selection.value = prefs.getString("tree", null)?.let {
            VideoFolder(
                Uri.parse(it),
                prefs.getString("name", null).orEmpty(),
                prefs.getBoolean("recursive", false),
                prefs.getBoolean("ownsGrant", false),
            )
        }
    }

    suspend fun select(context: Context, uri: Uri?) = changes.withLock {
        val previous = selection.value
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val picked = uri?.let { tree ->
                require(tree.scheme == "content" && DocumentsContract.isTreeUri(tree))
                val root = DocumentsContract.buildDocumentUriUsingTree(
                    tree, DocumentsContract.getTreeDocumentId(tree),
                )
                val name = resolver.query(
                    root, arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null,
                )?.use { cursor ->
                    check(cursor.moveToFirst() && cursor.getString(1) == Document.MIME_TYPE_DIR)
                    cursor.getString(0)
                }
                check(!name.isNullOrBlank())
                val alreadyGranted = resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }
                resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val same = previous?.takeIf { it.tree == tree }
                VideoFolder(tree, name, same?.recursive ?: false, same?.ownsGrant == true || !alreadyGranted)
            }
            prefs.edit()
                .putString("tree", picked?.tree?.toString())
                .putString("name", picked?.name)
                .putBoolean("recursive", picked?.recursive == true)
                .putBoolean("ownsGrant", picked?.ownsGrant == true)
                .apply()
            // Downloads may use the same tree. Keep their read/write grant intact.
            if (previous != null && previous.ownsGrant && previous.tree != picked?.tree) {
                runCatching {
                    val sharedWithDownloads = resolver.persistedUriPermissions.any {
                        it.uri == previous.tree && it.isWritePermission
                    }
                    if (!sharedWithDownloads) {
                        resolver.releasePersistableUriPermission(previous.tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
            }
            selection.value = picked
        }
    }

    suspend fun includeSubfolders(enabled: Boolean) = changes.withLock {
        val current = selection.value ?: return@withLock
        prefs.edit().putBoolean("recursive", enabled).apply()
        selection.value = current.copy(recursive = enabled)
    }

    fun progress(profileId: Int, id: String): Pair<Long, Long> =
        prefs.getLong("position.$profileId.$id", 0L) to prefs.getLong("duration.$profileId.$id", 0L)

    fun saveProgress(profileId: Int, id: String, position: Long, duration: Long) {
        val key = "$profileId.$id"
        val edit = prefs.edit()
        if (position == 0L) {
            edit.remove("position.$key").remove("duration.$key")
        } else {
            edit.putLong("position.$key", position).putLong("duration.$key", duration)
        }
        edit.apply()
    }
}

internal actual fun saveLocalVideoProgress(
    profileId: Int,
    id: String,
    positionMs: Long,
    durationMs: Long,
    ended: Boolean,
) {
    val position = localResumePosition(positionMs, durationMs, ended) ?: return
    LocalVideoStore.saveProgress(profileId, id, position, durationMs)
}

// Avoid using filenames or paths as progress and player track preference keys.
internal fun FolderEntry.mediaId(): String {
    val identity = "$uri|$size|$modified"
    val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
    return "local-" + android.util.Base64.encodeToString(
        digest, android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING,
    )
}
