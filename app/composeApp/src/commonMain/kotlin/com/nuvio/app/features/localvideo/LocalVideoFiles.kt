package com.nuvio.app.features.localvideo

internal const val LOCAL_VIDEO_TYPE = "local-video"

internal data class FolderEntry(
    val uri: String,
    val name: String,
    val mime: String,
    val size: Long?,
    val modified: Long,
)

internal data class LocalVideo(
    val file: FolderEntry,
    val directory: String,
    val subtitles: List<FolderEntry>,
)

private val videoExtensions = setOf(
    "3g2", "3gp", "3gpp", "asf", "avi", "divx", "dv", "f4v", "flv", "m2t", "m2ts",
    "m4v", "mkv", "mov", "mp4", "mpe", "mpeg", "mpg", "mts", "ogm", "ogv", "rm",
    "rmvb", "ts", "vob", "webm", "wmv",
)
private val subtitleExtensions = setOf("srt", "vtt", "webvtt", "ass", "ssa", "ttml", "dfxp")
private val nonVideos = setOf("part", "tmp", "crdownload", "download", "m3u8", "m3u", "mpd")
private val FolderEntry.extension get() = name.substringAfterLast('.', "").lowercase()
internal val FolderEntry.stem get() = name.substringBeforeLast('.').ifBlank { name }

private fun FolderEntry.isVideo(): Boolean {
    if (extension in nonVideos || extension in subtitleExtensions) return false
    return mime.startsWith("video/", ignoreCase = true) ||
        (extension in videoExtensions && !mime.startsWith("audio/", true) && !mime.startsWith("image/", true))
}

// Match sidecars only to videos in this directory. Prefer the longest exact stem so that
// "Film.en.srt" belongs to "Film.en.mkv" when "Film.mkv" also exists.
internal fun videosInDirectory(directory: String, entries: List<FolderEntry>): List<LocalVideo> {
    val files = entries.filter { it.name.isNotBlank() && !it.name.startsWith('.') && it.size != 0L }
    val videos = files.filter { it.isVideo() }
    val stems = videos.mapTo(mutableSetOf()) { it.stem.lowercase() }
    val tracks = mutableMapOf<String, MutableList<FolderEntry>>()
    for (file in files) {
        if (file.extension !in subtitleExtensions) continue
        var candidate = file.stem.lowercase()
        while (candidate !in stems && '.' in candidate) candidate = candidate.substringBeforeLast('.')
        if (candidate in stems) tracks.getOrPut(candidate) { mutableListOf() }.add(file)
    }
    return videos.map { video ->
        LocalVideo(video, directory, tracks[video.stem.lowercase()].orEmpty().sortedBy { it.name })
    }
}

internal fun LocalVideo.subtitleLanguage(track: FolderEntry): String {
    val tag = track.stem.drop(file.stem.length).removePrefix(".").substringBefore('.')
    return tag.takeIf { it.matches(languageTag) }?.lowercase() ?: "und"
}

private val languageTag = Regex("[a-zA-Z]{2,3}(-[a-zA-Z]{2,4})?")

// A null result leaves the existing position alone, e.g. while an engine is loading.
// Zero clears it after completion so opening the same file again starts at the beginning.
internal fun localResumePosition(positionMs: Long, durationMs: Long, ended: Boolean): Long? = when {
    ended -> 0L
    durationMs <= 0L || positionMs < 0L -> null
    positionMs >= durationMs * 0.98 -> 0L
    else -> positionMs
}
