package com.nuvio.app.features.player

/** Auto mode opens every file in ExoPlayer and checks the loaded media's seek capability. */
internal fun resolveAutoPlaybackEngine(
    playbackEngineSetting: AndroidPlaybackEngine,
): AndroidPlaybackEngine? =
    AndroidPlaybackEngine.ExoPlayer.takeIf { playbackEngineSetting == AndroidPlaybackEngine.Auto }

internal fun isAnimeContent(
    videoId: String?,
    genres: List<String>,
    country: String?,
): Boolean {
    val hasAnimeId = videoId?.startsWith("kitsu:") == true ||
        videoId?.startsWith("mal:") == true ||
        videoId?.startsWith("anilist:") == true
    if (hasAnimeId) return true

    if (genres.any { it.equals("anime", ignoreCase = true) }) return true

    return genres.any { it.equals("animation", ignoreCase = true) } && isJapan(country)
}

// TMDB enrichment rewrites `country` as comma-joined ISO codes ("US, GB"), addon metadata as
// full names ("Japan") — match whole comma-separated tokens.
private fun isJapan(country: String?): Boolean =
    country?.split(',')?.any { token ->
        val value = token.trim()
        value.equals("japan", ignoreCase = true) || value.equals("jp", ignoreCase = true)
    } == true
