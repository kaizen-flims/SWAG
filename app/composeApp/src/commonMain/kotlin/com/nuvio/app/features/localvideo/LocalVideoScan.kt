package com.nuvio.app.features.localvideo

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class VideoDirectory(
    val files: List<FolderEntry>,
    val children: List<Pair<String, String>>,
)

internal data class VideoScan(val videos: List<LocalVideo>, val partial: Boolean)

// A provider may expose the same directory under several parents. Never follow a
// directory twice. A failed root is distinct from a readable folder with no videos.
internal suspend fun scanVideoTree(
    root: String,
    recursive: Boolean,
    read: (String) -> VideoDirectory?,
): VideoScan? {
    val pending = ArrayDeque<Pair<String, String>>()
    val visited = mutableSetOf(root)
    val videos = mutableListOf<LocalVideo>()
    var partial = false
    pending.add(root to "")
    while (pending.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val (id, path) = pending.removeFirst()
        val listing = read(id)
        if (listing == null) {
            if (id == root) return null
            partial = true
            continue
        }
        videos += videosInDirectory(path, listing.files)
        if (recursive) {
            for ((child, name) in listing.children) {
                if (name.startsWith('.') || !visited.add(child)) continue
                pending.add(child to if (path.isEmpty()) name else "$path/$name")
            }
        }
    }
    return VideoScan(
        videos.distinctBy { it.file.uri }
            .sortedWith(compareBy({ it.directory.lowercase() }, { it.file.name.lowercase() })),
        partial,
    )
}
