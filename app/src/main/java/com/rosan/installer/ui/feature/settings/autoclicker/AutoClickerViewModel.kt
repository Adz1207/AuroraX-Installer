// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.ui.feature.settings.autoclicker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosan.installer.domain.autoclicker.AutoClickerController
import com.rosan.installer.domain.autoclicker.AutoClickerSpeedPreset
import com.rosan.installer.domain.autoclicker.AutoClickerState
import com.rosan.installer.domain.autoclicker.AutoClickerSwipePreset
import com.rosan.installer.domain.autoclicker.AutoClickerTargetApp
import com.rosan.installer.domain.autoclicker.AutoClickerTargetType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AutoClickerAction {
    data class RefreshEnvironment(val probeRoot: Boolean = true) : AutoClickerAction

    data object LoadUserApps : AutoClickerAction

    data class SelectTargetApp(val app: AutoClickerTargetApp) : AutoClickerAction

    data object StartOverlayAndLaunchApp : AutoClickerAction

    data object LaunchSelectedApp : AutoClickerAction

    data class SelectInitialTargetType(val type: AutoClickerTargetType) : AutoClickerAction

    data class SelectSpeedPreset(val preset: AutoClickerSpeedPreset) : AutoClickerAction

    data class UpdateCustomInterval(val intervalMs: Long) : AutoClickerAction

    data class SelectSwipePreset(val preset: AutoClickerSwipePreset) : AutoClickerAction

    data class UpdateCustomSwipeDuration(val durationMs: Long) : AutoClickerAction

    data class SetJitterEnabled(val enabled: Boolean) : AutoClickerAction

    data class UpdateMaxClicks(val maxClicks: Int) : AutoClickerAction

    data class SaveScript(val name: String) : AutoClickerAction

    data class LoadScript(val scriptId: String) : AutoClickerAction

    data class DeleteScript(val scriptId: String) : AutoClickerAction

    data object StartOverlay : AutoClickerAction

    data object StopOverlay : AutoClickerAction

    data object ToggleClicking : AutoClickerAction

    data object ClearError : AutoClickerAction
}

class AutoClickerViewModel(
    private val controller: AutoClickerController,
) : ViewModel() {
    val state: StateFlow<AutoClickerState> = controller.state

    private val mutableUserApps = MutableStateFlow<List<AutoClickerTargetApp>>(emptyList())
    val userApps: StateFlow<List<AutoClickerTargetApp>> = mutableUserApps.asStateFlow()

    private val mutableIsLoadingApps = MutableStateFlow(false)
    val isLoadingApps: StateFlow<Boolean> = mutableIsLoadingApps.asStateFlow()

    init {
        viewModelScope.launch {
            controller.refreshEnvironment(probeRoot = true)
        }
    }

    fun dispatch(action: AutoClickerAction) {
        when (action) {
            is AutoClickerAction.RefreshEnvironment -> {
                viewModelScope.launch {
                    controller.refreshEnvironment(probeRoot = action.probeRoot)
                }
            }

            AutoClickerAction.LoadUserApps -> {
                if (mutableIsLoadingApps.value) return
                viewModelScope.launch {
                    mutableIsLoadingApps.value = true
                    try {
                        mutableUserApps.value = controller.loadUserApps()
                    } finally {
                        mutableIsLoadingApps.value = false
                    }
                }
            }

            is AutoClickerAction.SelectTargetApp -> {
                controller.selectTargetApp(action.app)
            }

            AutoClickerAction.StartOverlayAndLaunchApp -> {
                if (controller.startOverlay()) {
                    val _ = controller.launchSelectedApp()
                }
            }

            AutoClickerAction.LaunchSelectedApp -> {
                val _ = controller.launchSelectedApp()
            }

            is AutoClickerAction.SelectInitialTargetType -> {
                controller.setInitialTargetType(action.type)
            }

            is AutoClickerAction.SelectSpeedPreset -> {
                if (action.preset.intervalMs > 0L) {
                    controller.updateInterval(action.preset.intervalMs)
                }
            }

            is AutoClickerAction.UpdateCustomInterval -> {
                controller.updateInterval(action.intervalMs)
            }

            is AutoClickerAction.SelectSwipePreset -> {
                if (action.preset.durationMs > 0L) {
                    controller.updateSwipeDuration(action.preset.durationMs)
                }
            }

            is AutoClickerAction.UpdateCustomSwipeDuration -> {
                controller.updateSwipeDuration(action.durationMs)
            }

            is AutoClickerAction.SetJitterEnabled -> {
                controller.setJitterEnabled(action.enabled)
            }

            is AutoClickerAction.UpdateMaxClicks -> {
                controller.updateMaxClicks(action.maxClicks)
            }

            is AutoClickerAction.SaveScript -> {
                val _ = controller.saveCurrentScript(action.name)
            }

            is AutoClickerAction.LoadScript -> {
                val _ = controller.loadScript(action.scriptId)
            }

            is AutoClickerAction.DeleteScript -> {
                controller.deleteScript(action.scriptId)
            }

            AutoClickerAction.StartOverlay -> {
                val _ = controller.startOverlay()
            }

            AutoClickerAction.StopOverlay -> {
                controller.stopOverlay()
            }

            AutoClickerAction.ToggleClicking -> {
                controller.toggleClicking()
            }

            AutoClickerAction.ClearError -> {
                controller.clearError()
            }
        }
    }
}
