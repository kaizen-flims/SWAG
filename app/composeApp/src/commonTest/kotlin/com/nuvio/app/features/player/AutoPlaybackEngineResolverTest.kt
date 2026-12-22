package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoPlaybackEngineResolverTest {
    @Test
    fun autoStartsWithExoPlayerForEveryTitle() {
        assertEquals(AndroidPlaybackEngine.ExoPlayer, resolveAutoPlaybackEngine(AndroidPlaybackEngine.Auto))
    }

    @Test
    fun explicitEngineSelectionsAreLeftAlone() {
        assertNull(resolveAutoPlaybackEngine(AndroidPlaybackEngine.ExoPlayer))
        assertNull(resolveAutoPlaybackEngine(AndroidPlaybackEngine.Libmpv))
    }

    @Test
    fun absentPreferenceDefaultsToAuto() {
        assertEquals(AndroidPlaybackEngine.Auto, PlayerSettingsUiState().androidPlaybackEngine)
    }

    @Test
    fun animeRecognitionStillWorksForAnimeRenderingSettings() {
        listOf("kitsu:7442", "mal:12345", "anilist:21", "mal:12345:3").forEach {
            assertTrue(isAnimeContent(it, emptyList(), null))
        }
        assertTrue(isAnimeContent(null, listOf("Action", "ANIME"), null))
        listOf("Japan", "japan", "JP", "jp", "United States, Japan", "US, JP").forEach {
            assertTrue(isAnimeContent(null, listOf("Animation"), it))
        }
        listOf("US, GB", "United States", "JPX", "", "   ", null).forEach {
            assertFalse(isAnimeContent(null, listOf("Animation"), it))
        }
        assertFalse(isAnimeContent("tt0137523", listOf("Drama"), "Japan"))
    }

    @Test
    fun urlBasenameIsUsedAsFilenameOnlyWhenItLooksLikeAFile() {
        assertEquals(
            "Movie.2024.HDR10.mkv",
            sourceFilenameFromUrl("https://example.com/dl/Movie.2024.HDR10.mkv?token=abc"),
        )
        assertNull(sourceFilenameFromUrl("https://example.com/dl/segment"))
        assertNull(sourceFilenameFromUrl("https://example.com/"))
        assertNull(sourceFilenameFromUrl(null))
    }
}
