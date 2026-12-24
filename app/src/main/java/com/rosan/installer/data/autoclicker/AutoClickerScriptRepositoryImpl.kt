// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.data.autoclicker

import android.content.Context
import com.rosan.installer.domain.autoclicker.AutoClickerScriptRepository
import com.rosan.installer.domain.autoclicker.AutoClickerScriptStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import timber.log.Timber

class AutoClickerScriptRepositoryImpl(
    private val context: Context,
    private val json: Json,
) : AutoClickerScriptRepository {
    private val mutex = Mutex()

    private fun storeFile(): File = File(context.filesDir, STORE_FILE_NAME)

    override suspend fun loadStore(): AutoClickerScriptStore = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = storeFile()
            if (!file.exists()) return@withLock AutoClickerScriptStore()
            try {
                val content = file.readText()
                if (content.isBlank()) {
                    AutoClickerScriptStore()
                } else {
                    json.decodeFromString(AutoClickerScriptStore.serializer(), content)
                }
            } catch (e: Exception) {
                Timber.w(e, "Failed to read AutoClicker scripts store; falling back to empty store")
                AutoClickerScriptStore()
            }
        }
    }

    override suspend fun saveStore(store: AutoClickerScriptStore) = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val file = storeFile()
                val tmp = File(context.filesDir, "$STORE_FILE_NAME.tmp")
                val encoded = json.encodeToString(AutoClickerScriptStore.serializer(), store)
                tmp.writeText(encoded)
                if (!tmp.renameTo(file)) {
                    file.writeText(encoded)
                    val _ = tmp.delete()
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to persist AutoClicker scripts store")
            }
        }
    }

    companion object {
        private const val STORE_FILE_NAME = "autoclicker_scripts.json"
    }
}
