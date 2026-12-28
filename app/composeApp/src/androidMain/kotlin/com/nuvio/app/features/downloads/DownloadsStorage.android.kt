package com.nuvio.app.features.downloads

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object DownloadsStorage {
    private const val preferencesName = "nuvio_downloads"
    private const val payloadKey = "downloads_payload"
    private const val downloadLocationUriKey = "download_location_uri"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(): String? =
        preferences?.getString(ProfileScopedKey.of(payloadKey), null)

    actual fun savePayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(payloadKey), payload)
            ?.apply()
    }

    actual fun getDownloadLocationUri(): String? {
        val prefs = preferences ?: return null
        if (prefs.contains(downloadLocationUriKey)) return prefs.getString(downloadLocationUriKey, null)?.takeIf { it.isNotBlank() }
        val legacy = prefs.getString(ProfileScopedKey.of(downloadLocationUriKey), null)
        if (legacy != null) prefs.edit().putString(downloadLocationUriKey, legacy).apply()
        return legacy
    }

    actual fun setDownloadLocationUri(uri: String?) {
        preferences
            ?.edit()
            ?.putString(downloadLocationUriKey, uri.orEmpty())
            ?.apply()
    }
}
