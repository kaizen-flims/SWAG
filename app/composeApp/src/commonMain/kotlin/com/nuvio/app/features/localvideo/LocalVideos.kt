package com.nuvio.app.features.localvideo

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import com.nuvio.app.features.player.PlayerLaunch
import com.nuvio.app.features.streams.StreamSubtitle

@Composable
internal expect fun LocalVideoLibrary(
    listState: LazyListState,
    onPlay: (PlayerLaunch) -> Unit,
)

@Composable
internal expect fun LocalVideoSettings(isTablet: Boolean)

internal expect fun saveLocalVideoProgress(
    profileId: Int,
    id: String,
    positionMs: Long,
    durationMs: Long,
    ended: Boolean,
)

internal fun LocalVideo.playerLaunch(
    profileId: Int,
    id: String,
    provider: String,
    positionMs: Long,
) = PlayerLaunch(
    profileId = profileId,
    title = file.stem,
    sourceUrl = file.uri,
    sourceFilename = file.name,
    streamTitle = file.name,
    providerName = provider,
    contentType = LOCAL_VIDEO_TYPE,
    parentMetaType = LOCAL_VIDEO_TYPE,
    parentMetaId = id,
    // Leave videoId unset. There is no catalogue item to look up from add-ons.
    initialPositionMs = positionMs,
    externalSubtitles = subtitles.map { track ->
        StreamSubtitle(url = track.uri, name = track.name, language = subtitleLanguage(track))
    },
)
