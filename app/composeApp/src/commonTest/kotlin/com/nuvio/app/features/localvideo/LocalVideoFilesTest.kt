package com.nuvio.app.features.localvideo

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalVideoFilesTest {
    private fun file(name: String, mime: String = "application/octet-stream", size: Long? = 1024L) =
        FolderEntry("content://provider/tree/library/document/$name", name, mime, size, 1L)

    @Test
    fun selectsVideoMimeOrKnownContainersAndIgnoresPartialsAndHiddenFiles() {
        val files = listOf(
            file("Film.MKV"), file("movie", "video/mp4", null), file("Trailer.webM"),
            file("voice.mp4", "audio/mp4"), file("clip.mp4.part", "video/mp4"),
            file(".thumb.mp4"), file("poster.jpeg", "image/jpeg"), file("notes.txt"),
            file("empty.avi", size = 0), file("playlist.m3u8"), file("Movie.srt"),
        )
        assertEquals(
            listOf("Film.MKV", "movie", "Trailer.webM"),
            videosInDirectory("", files).map { it.file.name },
        )
    }

    @Test
    fun matchesSidecarsToTheClosestFilenameAndPreservesLanguage() {
        val videos = videosInDirectory(
            "",
            listOf(
                file("Film.mkv"), file("Film.en.mp4"), file("FILM.srt"), file("Film.en.ass"),
                file("film.bn.forced.vtt"), file("Film2.en.srt"), file("film.pt-BR.ssa"),
            ),
        )
        val film = videos.first()
        assertEquals(listOf("und", "bn", "pt-br"), film.subtitles.map(film::subtitleLanguage))
        assertEquals("Film.en.ass", videos.last().subtitles.single().name)
    }

    @Test
    fun defaultScanOnlyQueriesThePickedFolder() = runTest {
        val calls = mutableListOf<String>()
        val scan = scanVideoTree("selected", recursive = false) { id ->
            calls += id
            VideoDirectory(listOf(file("Only.mp4")), listOf("camera" to "Camera"))
        }
        assertEquals(listOf("selected"), calls)
        assertEquals("Only.mp4", scan?.videos?.single()?.file?.name)
    }

    @Test
    fun recursiveScanAvoidsCyclesAndHiddenDirectoriesAndScopesSubtitles() = runTest {
        val calls = mutableListOf<String>()
        val scan = scanVideoTree("root", recursive = true) { id ->
            calls += id
            when (id) {
                "root" -> VideoDirectory(
                    listOf(file("Episode.srt")),
                    listOf("s" to "Season", "s" to "Duplicate", "hidden" to ".Trash"),
                )
                "s" -> VideoDirectory(listOf(file("Episode.mp4")), listOf("root" to "Cycle"))
                else -> error("Unexpected directory")
            }
        }
        assertEquals(listOf("root", "s"), calls)
        val episode = checkNotNull(scan).videos.single()
        assertEquals("Season", episode.directory)
        assertTrue(episode.subtitles.isEmpty())
        assertFalse(scan.partial)
    }

    @Test
    fun distinguishesRevokedEmptyAndPartiallyReadableFolders() = runTest {
        assertNull(scanVideoTree("missing", true) { null })
        val empty = scanVideoTree("empty", false) { VideoDirectory(emptyList(), emptyList()) }
        assertEquals(VideoScan(emptyList(), false), empty)
        val partial = scanVideoTree("movies", true) { id ->
            if (id == "movies") VideoDirectory(listOf(file("Film.mkv")), listOf("bad" to "Broken")) else null
        }
        assertTrue(checkNotNull(partial).partial)
        assertEquals(1, partial.videos.size)
    }

    @Test
    fun invalidSnapshotLeavesProgressAloneAndFinishedVideoRestarts() {
        assertNull(localResumePosition(0, 0, false))
        assertNull(localResumePosition(-1, 30_000, false))
        assertEquals(12_345L, localResumePosition(12_345, 30_000, false))
        assertEquals(0L, localResumePosition(29_700, 30_000, false))
        assertEquals(0L, localResumePosition(0, 0, true))
    }
}
