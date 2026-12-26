// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.data.aurora

import android.content.Context
import com.rosan.installer.domain.aurora.preset.AuroraDefaultPresetConfig
import com.rosan.installer.domain.aurora.preset.AuroraDefaultPresetManager
import com.rosan.installer.domain.aurora.preset.sanitizePresetEnvelope
import com.rosan.installer.domain.settings.model.backup.BackupEnvelope
import com.rosan.installer.domain.settings.repository.AppSettingsRepository
import com.rosan.installer.domain.settings.repository.BackupRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

class AuroraDefaultPresetManagerImpl(
    private val context: Context,
    private val client: OkHttpClient,
    private val appSettingsRepository: AppSettingsRepository,
    private val backupRepository: BackupRepository,
) : AuroraDefaultPresetManager {

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val presetJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val presetClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(8L, TimeUnit.SECONDS)
            .readTimeout(10L, TimeUnit.SECONDS)
            .writeTimeout(8L, TimeUnit.SECONDS)
            .build()
    }

    private val applyMutex = Mutex()

    override suspend fun applyDefaultPresetIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        if (prefs.getBoolean(KEY_PRESET_APPLIED, false)) {
            return@withContext false
        }

        applyMutex.withLock {
            if (prefs.getBoolean(KEY_PRESET_APPLIED, false)) {
                return@withLock false
            }

            val remoteEnvelope = fetchRemotePresetIfAllowed()
            if (remoteEnvelope != null) {
                val appliedRemote = tryRestoreEnvelope(remoteEnvelope, source = "remote R2")
                if (appliedRemote) {
                    markApplied()
                    return@withLock true
                }
            }

            val builtInEnvelope = parseEnvelope(AuroraDefaultPresetConfig.BUILT_IN_PRESET_JSON)
            if (builtInEnvelope == null) {
                Timber.e("Failed to parse built-in Aurora default preset JSON")
                return@withLock false
            }

            val appliedBuiltIn = tryRestoreEnvelope(builtInEnvelope, source = "built-in fallback")
            if (appliedBuiltIn) {
                markApplied()
                true
            } else {
                false
            }
        }
    }

    private suspend fun fetchRemotePresetIfAllowed(): BackupEnvelope? {
        val allowInternet = try {
            appSettingsRepository.preferencesFlow.first().allowInternetAccess
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!allowInternet) {
            Timber.d("applyDefaultPresetIfNeeded: internet access disabled, using built-in preset")
            return null
        }

        return try {
            val request = Request.Builder()
                .url(AuroraDefaultPresetConfig.DEFAULT_PRESET_URL)
                .get()
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .build()

            presetClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Timber.d("Remote default preset HTTP ${response.code}; falling back to built-in preset")
                    return null
                }
                val body = response.body.string()
                parseEnvelope(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Failed to fetch remote default preset; falling back to built-in preset")
            null
        }
    }

    private fun parseEnvelope(rawJson: String): BackupEnvelope? = try {
        val decoded = presetJson.decodeFromString<BackupEnvelope>(rawJson)
        sanitizePresetEnvelope(decoded)
    } catch (e: Exception) {
        Timber.w(e, "Failed to decode Aurora default preset JSON")
        null
    }

    private suspend fun tryRestoreEnvelope(envelope: BackupEnvelope, source: String): Boolean = try {
        val result = backupRepository.restoreBackup(envelope)
        Timber.i(
            "Applied Aurora default preset from %s (profiles=%d, settings=%d, ignored=%d)",
            source,
            result.restoredProfiles,
            result.restoredSettings,
            result.ignoredSettings,
        )
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.e(e, "Failed to apply Aurora default preset from %s", source)
        false
    }

    private fun markApplied() {
        prefs.edit().putBoolean(KEY_PRESET_APPLIED, true).apply()
    }

    companion object {
        private const val PREFS_NAME = "aurora_default_preset_prefs"
        private const val KEY_PRESET_APPLIED = "default_preset_applied_v1"
    }
}
