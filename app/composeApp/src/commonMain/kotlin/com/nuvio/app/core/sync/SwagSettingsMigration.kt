package com.nuvio.app.core.sync

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.auth.AuthStorage
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.SettingsConfigTransfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonElement

// Increment only for a deliberately released, new one-time preset.
internal const val SWAG_DEFAULTS_REVISION = 1
internal const val SWAG_DEFAULTS_REVISION_KEY = "swag_defaults_revision"

internal data class SwagMigrationToken(val userId: String, val profileId: Int)

internal object SwagSettingsMigration {
    @kotlin.concurrent.Volatile
    private var preset: JsonObject? = null
    private val deviceMutex = Mutex()
    val enabled: Boolean get() = preset != null

    fun initialize(content: String) {
        val config = SettingsConfigTransfer.parse(content)
        check(config != null && !config.includesSensitiveData) { "Invalid bundled SWAG preset" }
        preset = config.settings
    }

    fun token(profileId: Int): SwagMigrationToken? {
        val auth = AuthRepository.state.value as? AuthState.Authenticated ?: return null
        if (ProfileRepository.activeProfileId != profileId) return null
        return SwagMigrationToken(auth.userId, profileId)
    }

    fun isCurrent(token: SwagMigrationToken): Boolean = this.token(token.profileId) == token

    fun needsCloudMigration(profileId: Int): Boolean {
        val token = token(profileId) ?: return false
        return enabled && (!completed(token, "profile") || !completed(token, "home") ||
            !completed(token, "device"))
    }

    private fun key(token: SwagMigrationToken, section: String, state: String) =
        "swag_defaults_${SWAG_DEFAULTS_REVISION}_${token.userId}_${token.profileId}_${section}_${state}"

    fun applied(token: SwagMigrationToken, section: String): Boolean =
        AuthStorage.loadFlag(key(token, section, "applied"))

    fun completed(token: SwagMigrationToken, section: String): Boolean =
        AuthStorage.loadFlag(key(token, section, "complete"))

    fun markApplied(token: SwagMigrationToken, section: String) =
        AuthStorage.saveFlag(key(token, section, "applied"), true)

    fun markCompleted(token: SwagMigrationToken, section: String) {
        markApplied(token, section)
        AuthStorage.saveFlag(key(token, section, "complete"), true)
    }

    suspend fun applyCloudSection(token: SwagMigrationToken, section: String): Boolean =
        withContext(Dispatchers.Main) {
            if (!isCurrent(token)) return@withContext false
            val config = preset ?: return@withContext false
            SettingsConfigTransfer.importPresetSections(selectSwagPresetSections(config, section)) &&
                isCurrent(token)
        }

    // Apply device-only preferences after the authenticated profile's full pull.
    // Guests have no cloud settings, so their entire preset is applied locally.
    suspend fun applyDeviceSettings(profileId: Int, guest: Boolean) = deviceMutex.withLock {
        val token = token(profileId) ?: return@withLock
        if (!enabled || completed(token, "device")) return@withLock
        withContext(Dispatchers.Main) {
            if (!isCurrent(token)) return@withContext
            val config = preset ?: return@withContext
            val selected = if (guest) config else selectSwagPresetSections(config, "device")
            if (SettingsConfigTransfer.importPresetSections(selected) && isCurrent(token)) {
                markCompleted(token, "device")
            }
        }
    }
}

private val profilePresetKeys = setOf(
    "theme", "poster_card_style", "custom_poster", "card_depth_style",
    "player", "stream_badges", "meta_screen", "continue_watching",
)

// Leave unspecified credentials, account data, library, tracking and collections alone.
internal fun selectSwagPresetSections(settings: JsonObject, section: String): JsonObject {
    val general = settings["general"] as? JsonObject
    val home = settings["home"] as? JsonObject
    val result = when (section) {
        "profile" -> settings.filterKeys { it in profilePresetKeys }.toMutableMap().apply {
            general?.get("episode_release_alerts_enabled")?.let {
                put("general", JsonObject(mapOf("episode_release_alerts_enabled" to it)))
            }
        }
        "home" -> mutableMapOf<String, JsonElement>().apply {
            home?.get("catalogs")?.let { put("home", JsonObject(mapOf("catalogs" to it))) }
        }
        "device" -> settings.filterKeys {
            it !in profilePresetKeys && it !in setOf("general", "home", "debrid", "tmdb", "mdblist", "omdb", "addons", "live_tv")
        }.toMutableMap().apply {
            general?.let { put("general", JsonObject(it - "episode_release_alerts_enabled")) }
            home?.let { put("home", JsonObject(it - "catalogs")) }
        }
        else -> error("Unknown SWAG migration section")
    }
    return JsonObject(result)
}
