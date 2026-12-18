package com.nuvio.app.features.localvideo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LocalVideoLaunchTest {
    @Test
    fun sendsTheOriginalDocumentAndSidecarsToTheBuiltInPlayer() {
        val video = FolderEntry("content://provider/tree/3/document/7", "Film.mkv", "video/x-matroska", 321, 100)
        val sidecar = FolderEntry("content://provider/tree/3/document/8", "Film.bn.srt", "text/plain", 10, 110)
        val launch = videosInDirectory("", listOf(video, sidecar)).single().playerLaunch(
            profileId = 2, id = "local-test", provider = "Local videos", positionMs = 78_000L,
        )
        assertEquals(2, launch.profileId)
        assertEquals("Film", launch.title)
        assertEquals(video.uri, launch.sourceUrl)
        assertEquals("Film.mkv", launch.sourceFilename)
        assertEquals(78_000L, launch.initialPositionMs)
        assertEquals(sidecar.uri, launch.externalSubtitles.single().url)
        assertEquals("bn", launch.externalSubtitles.single().language)
        assertEquals(LOCAL_VIDEO_TYPE, launch.parentMetaType)
        assertEquals("local-test", launch.parentMetaId)
        assertNull(launch.videoId)
    }
}
