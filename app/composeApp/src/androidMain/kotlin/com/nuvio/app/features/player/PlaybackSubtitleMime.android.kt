package com.nuvio.app.features.player

import android.net.Uri
import android.provider.DocumentsContract
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import com.nuvio.app.features.streams.StreamSubtitle

internal fun startupSubtitleConfigurations(
    subtitles: List<StreamSubtitle>,
): List<MediaItem.SubtitleConfiguration> =
    subtitles.mapNotNull { subtitle ->
        if (!subtitle.url.isLocalSubtitleUri()) return@mapNotNull null
        val uri = Uri.parse(subtitle.url)
        // Document IDs can be opaque. For local sidecars we also have the original filename.
        val filename = subtitle.name
        val path = if (uri.scheme == "content" && DocumentsContract.isTreeUri(uri) && !filename.isNullOrBlank()) {
            "track." + filename.substringAfterLast('.')
        } else subtitle.url
        MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(PlayerSubtitleUtils.mimeTypeFromUrl(path))
            .setLanguage(subtitle.language)
            .setLabel(subtitle.name ?: subtitle.language)
            .setRoleFlags(C.ROLE_FLAG_SUBTITLE)
            .build()
    }
