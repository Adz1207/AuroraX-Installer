// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.autoclicker

interface AutoClickerScriptRepository {
    suspend fun loadStore(): AutoClickerScriptStore

    suspend fun saveStore(store: AutoClickerScriptStore)
}
