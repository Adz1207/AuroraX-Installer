// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.ui.feature.settings.autoclicker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosan.installer.domain.autoclicker.AutoClickerController
import com.rosan.installer.domain.autoclicker.AutoClickerSpeedPreset
import com.rosan.installer.domain.autoclicker.AutoClickerState
import com.rosan.installer.domain.autoclicker.AutoClickerSwipePreset
import com.rosan.installer.domain.autoclicker.AutoClickerTargetType
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface AutoClickerAction {
    data class RefreshEnvironment(val probeRoot: Boolean = true) : AutoClickerAction

    data class SelectInitialTargetType(val type: AutoClickerTargetType) : AutoClickerAction

    data class SelectSpeedPreset(val preset: AutoClickerSpeedPreset) : AutoClickerAction

    data class UpdateCustomInterval(val intervalMs: Long) : AutoClickerAction

    data class SelectSwipePreset(val preset: AutoClickerSwipePreset) : AutoClickerAction

    data class UpdateCustomSwipeDuration(val durationMs: Long) : AutoClickerAction

    data class SetJitterEnabled(val enabled: Boolean) : AutoClickerAction

    data class UpdateMaxClicks(val maxClicks: Int) : AutoClickerAction

    data object StartOverlay : AutoClickerAction

    data object StopOverlay : AutoClickerAction

    data object ToggleClicking : AutoClickerAction

    data object ClearError : AutoClickerAction
}

class AutoClickerViewModel(
    private val controller: AutoClickerController,
) : ViewModel() {
    val state: StateFlow<AutoClickerState> = controller.state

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
