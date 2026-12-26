// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.preset

import com.rosan.installer.domain.settings.model.backup.BackupEnvelope
import com.rosan.installer.domain.settings.model.backup.BackupHistoryEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

class AuroraDefaultPresetTest {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun builtInPresetDecodesCleanlyWithExpectedProfileAndSettings() {
        assertEquals(
            "https://dl.getauroramodule.my.id/default-config.json",
            AuroraDefaultPresetConfig.DEFAULT_PRESET_URL,
        )

        val envelope = json.decodeFromString<BackupEnvelope>(AuroraDefaultPresetConfig.BUILT_IN_PRESET_JSON)
        assertEquals(1, envelope.formatVersion)
        assertEquals(18, envelope.roomSchemaVersion)
        assertTrue(envelope.history.isEmpty(), "Built-in preset must not contain personal history")

        assertEquals(1, envelope.profiles.size)
        val profile = envelope.profiles.first()
        assertEquals("Aurora-admin", profile.description)
        assertEquals("root", profile.authorizer)
        assertEquals("com.android.vending", profile.installer)
        assertEquals(2, profile.installerMode)
        assertEquals(4, profile.installReason)
        assertTrue(profile.enableCustomizeInstallReason)
        assertTrue(profile.enableCustomizeUser)
        assertTrue(profile.allowDowngrade)
        assertTrue(profile.allowAllRequestedPermissions)
        assertTrue(profile.splitChooseAll)
        assertTrue(profile.apkChooseAll)

        assertEquals(16, envelope.settings.size)
        val settingsByKey = envelope.settings.associate { it.key to it.value }
        assertEquals("root", settingsByKey["authorizer"])
        assertEquals("MATERIAL3", settingsByKey["ui_family"])
        assertEquals("true", settingsByKey["theme_use_amoled"])
        assertEquals("KernelSU", settingsByKey["lab_root_implementation"])
        assertEquals("true", settingsByKey["enable_module_flash"])
        assertEquals("true", settingsByKey["show_live_activity"])
        assertEquals("30", settingsByKey["notification_success_auto_clear_seconds"])
        assertEquals("true", settingsByKey["uninstaller_use_biometric_auth"])
        assertEquals("2", settingsByKey["uninstall_flags"])
    }

    @Test
    fun sanitizePresetEnvelopeAlwaysStripsHistoryWhileKeepingProfilesAndSettings() {
        val base = json.decodeFromString<BackupEnvelope>(AuroraDefaultPresetConfig.BUILT_IN_PRESET_JSON)
        val withHistory = base.copy(
            history = listOf(
                BackupHistoryEntry(
                    operationType = "INSTALL",
                    status = "SUCCESS",
                    packageName = "com.example.private",
                    timestamp = 1798195502324L,
                    versionChange = "FRESH_INSTALL",
                    installMethod = "PACKAGE_MANAGER",
                    authorizer = "root",
                    installMode = "dialog",
                ),
            ),
        )

        val sanitized = sanitizePresetEnvelope(withHistory)
        assertTrue(sanitized.history.isEmpty())
        assertEquals(base.profiles, sanitized.profiles)
        assertEquals(base.settings, sanitized.settings)
    }
}
