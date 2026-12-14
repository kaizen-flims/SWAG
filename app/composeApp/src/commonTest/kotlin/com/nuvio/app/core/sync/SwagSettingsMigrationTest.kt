package com.nuvio.app.core.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SwagSettingsMigrationTest {
    private val settings = Json.parseToJsonElement("""{
        "theme":{"selected_theme":"CUSTOM"},
        "general":{"episode_release_alerts_enabled":true,"dns_provider":"cloudflare"},
        "home":{"catalogs":{"items":[]},"hero_enabled":true},
        "player":{},"plugins":{},"tmdb":{"api_key":"not-a-preset"}
    }""") as JsonObject

    @Test fun profilePresetDoesNotOverwriteDeviceOrCredentialSettings() {
        val profile = selectSwagPresetSections(settings, "profile")
        assertEquals(setOf("theme", "player", "general"), profile.keys)
        assertEquals(setOf("episode_release_alerts_enabled"), (profile["general"] as JsonObject).keys)
    }

    @Test fun homeCatalogAndDevicePreferencesAreDisjoint() {
        val home = selectSwagPresetSections(settings, "home")
        val device = selectSwagPresetSections(settings, "device")
        assertEquals(setOf("catalogs"), (home["home"] as JsonObject).keys)
        assertEquals(setOf("hero_enabled"), (device["home"] as JsonObject).keys)
        assertEquals(setOf("dns_provider"), (device["general"] as JsonObject).keys)
        assertFalse("tmdb" in device)
        assertFalse("theme" in device)
    }
}
