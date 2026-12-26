// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.preset

import com.rosan.installer.domain.aurora.catalog.AuroraCatalogConfig
import com.rosan.installer.domain.settings.model.backup.BackupEnvelope

object AuroraDefaultPresetConfig {
    const val DEFAULT_PRESET_URL: String = "${AuroraCatalogConfig.DEFAULT_R2_BASE_URL}/default-config.json"

    /**
     * Built-in fallback preset applied once when a license is first activated and the remote
     * R2 preset is unreachable or not yet uploaded. Personal install history is intentionally omitted.
     */
    const val BUILT_IN_PRESET_JSON: String = """{
  "formatVersion": 1,
  "appVersionName": "26.12",
  "appVersionCode": 1660,
  "roomSchemaVersion": 18,
  "createdAt": 1798202522859,
  "profiles": [
    {
      "backupId": 2,
      "description": "Aurora-admin",
      "authorizer": "root",
      "enableCustomizeInstallReason": true,
      "installReason": 4,
      "installerMode": 2,
      "installer": "com.android.vending",
      "enableCustomizeUser": true,
      "allowDowngrade": true,
      "allowAllRequestedPermissions": true,
      "splitChooseAll": true,
      "apkChooseAll": true,
      "createdAt": 1798202142170,
      "modifiedAt": 1798202142170
    }
  ],
  "scopes": [],
  "settings": [
    {"key": "user_read_scope_tips", "type": "boolean", "value": "true"},
    {"key": "authorizer", "type": "string", "value": "root"},
    {"key": "theme_use_amoled", "type": "boolean", "value": "true"},
    {"key": "ui_use_apple_floating_bar", "type": "boolean", "value": "false"},
    {"key": "ui_family", "type": "string", "value": "MATERIAL3"},
    {"key": "ui_use_miui_x", "type": "boolean", "value": "false"},
    {"key": "ui_use_miuix_os4", "type": "boolean", "value": "true"},
    {"key": "theme_palette_style", "type": "string", "value": "Content"},
    {"key": "lab_root_implementation", "type": "string", "value": "KernelSU"},
    {"key": "enable_module_flash", "type": "boolean", "value": "true"},
    {"key": "show_live_activity", "type": "boolean", "value": "true"},
    {"key": "show_mi_island", "type": "boolean", "value": "false"},
    {"key": "notification_success_auto_clear_seconds", "type": "int", "value": "30"},
    {"key": "installer_require_biometric_auth_mode", "type": "string", "value": "follow_config"},
    {"key": "uninstaller_use_biometric_auth", "type": "boolean", "value": "true"},
    {"key": "uninstall_flags", "type": "int", "value": "2"}
  ],
  "history": []
}"""
}

/**
 * Strips personal install/uninstall history from any remote or built-in preset envelope so
 * maintainer device history is never imported onto end-user devices.
 */
fun sanitizePresetEnvelope(envelope: BackupEnvelope): BackupEnvelope = envelope.copy(
    history = emptyList(),
)

interface AuroraDefaultPresetManager {
    /**
     * Applies the Aurora default configuration preset once on first successful license activation.
     * Prefers the remote R2 preset ([AuroraDefaultPresetConfig.DEFAULT_PRESET_URL]) when internet
     * access is allowed and falls back to [AuroraDefaultPresetConfig.BUILT_IN_PRESET_JSON].
     *
     * @return true if the preset was applied during this call; false if already applied or skipped/failed.
     */
    suspend fun applyDefaultPresetIfNeeded(): Boolean
}
