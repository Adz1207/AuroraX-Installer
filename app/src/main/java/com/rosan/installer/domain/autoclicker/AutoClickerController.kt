// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.autoclicker

import kotlinx.coroutines.flow.StateFlow

interface AutoClickerController {
    val state: StateFlow<AutoClickerState>

    suspend fun refreshEnvironment(probeRoot: Boolean = true)

    fun updateInterval(intervalMs: Long)

    fun updateSwipeDuration(durationMs: Long)

    fun setInitialTargetType(type: AutoClickerTargetType)

    fun setJitterEnabled(enabled: Boolean)

    fun updateMaxClicks(maxClicks: Int)

    fun setPoints(points: List<ClickPoint>)

    fun addPoint(x: Int, y: Int)

    fun addSwipePoint(startX: Int, startY: Int, endX: Int, endY: Int)

    fun togglePointType(id: Int)

    fun removeLastPoint()

    fun updatePointPosition(id: Int, x: Int, y: Int)

    fun updatePointEndPosition(id: Int, endX: Int, endY: Int)

    fun startOverlay(): Boolean

    fun stopOverlay()

    fun startClicking()

    fun stopClicking()

    fun toggleClicking()

    fun clearError()

    fun selectTargetApp(app: AutoClickerTargetApp?)

    fun launchSelectedApp(): Boolean

    suspend fun loadUserApps(): List<AutoClickerTargetApp>

    fun saveCurrentScript(name: String): AutoClickerScript?

    fun quickSaveCurrentScript(): AutoClickerScript?

    fun loadScript(scriptId: String): Boolean

    fun deleteScript(scriptId: String)
}
