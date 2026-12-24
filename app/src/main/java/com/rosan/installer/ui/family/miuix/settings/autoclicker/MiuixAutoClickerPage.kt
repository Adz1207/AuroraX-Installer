// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.ui.family.miuix.settings.autoclicker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosan.installer.R
import com.rosan.installer.domain.autoclicker.AutoClickerDefaults
import com.rosan.installer.domain.autoclicker.AutoClickerError
import com.rosan.installer.domain.autoclicker.AutoClickerSpeedPreset
import com.rosan.installer.domain.autoclicker.AutoClickerSwipePreset
import com.rosan.installer.domain.autoclicker.AutoClickerTargetType
import com.rosan.installer.ui.family.md3.settings.autoclicker.openOverlayPermissionSettings
import com.rosan.installer.ui.family.miuix.widgets.InstallerMiuixTopAppBar
import com.rosan.installer.ui.family.miuix.widgets.installerMiuixTopBarScroll
import com.rosan.installer.ui.feature.settings.autoclicker.AutoClickerAction
import com.rosan.installer.ui.feature.settings.autoclicker.AutoClickerViewModel
import com.rosan.installer.ui.miuix.theme.rememberMiuixBlurBackdrop
import com.rosan.installer.ui.miuix.widgets.InstallerMiuixBackdropSurface
import com.rosan.installer.ui.miuix.widgets.MiuixSettingsTipCard
import com.rosan.installer.ui.miuix.widgets.WarningCard
import com.rosan.installer.ui.theme.InstallerTheme
import com.rosan.installer.ui.util.OnLifecycleEvent
import org.koin.androidx.compose.koinViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun MiuixAutoClickerPage(
    enableBlur: Boolean,
    useOs4: Boolean = false,
    title: String,
    outerPadding: PaddingValues,
    viewModel: AutoClickerViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val isContentScrolled by remember { computedStateOf { listState.canScrollBackward } }
    val scrollBehavior = MiuixScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current
    val backdrop = rememberMiuixBlurBackdrop(enableBlur)

    OnLifecycleEvent(event = Lifecycle.Event.ON_RESUME) {
        viewModel.dispatch(AutoClickerAction.RefreshEnvironment(probeRoot = uiState.isRootAvailable != true))
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            InstallerMiuixTopAppBar(
                useOs4 = useOs4,
                backdrop = backdrop,
                isContentScrolled = isContentScrolled,
                title = title,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        InstallerMiuixBackdropSurface(
            backdrop = backdrop,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .installerMiuixTopBarScroll(scrollBehavior),
                contentPadding = PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection) + 12.dp,
                    top = innerPadding.calculateTopPadding() + 12.dp,
                    end = innerPadding.calculateEndPadding(layoutDirection) + 12.dp,
                    bottom = outerPadding.calculateBottomPadding() + 16.dp,
                ),
                overscrollEffect = null,
            ) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.defaultColors(
                            color = if (uiState.isOverlayActive) {
                                MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                            } else {
                                MiuixTheme.colorScheme.surfaceContainer
                            },
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = when {
                                        uiState.isRunning -> stringResource(R.string.autoclicker_status_running)
                                        uiState.isOverlayActive -> stringResource(R.string.autoclicker_status_overlay_ready)
                                        else -> stringResource(R.string.autoclicker_status_idle)
                                    },
                                    style = MiuixTheme.textStyles.headline2,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.28f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.autoclicker_no_accessibility_badge),
                                        style = MiuixTheme.textStyles.footnote1,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.primary,
                                    )
                                }
                            }

                            Text(
                                text = if (uiState.isOverlayActive) {
                                    stringResource(
                                        R.string.autoclicker_live_stats,
                                        uiState.config.points.size.coerceAtLeast(1),
                                        uiState.clickCount,
                                    )
                                } else {
                                    stringResource(R.string.autoclicker_subtitle)
                                },
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )

                            if (!uiState.hasOverlayPermission) {
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = stringResource(R.string.autoclicker_action_grant_overlay),
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    onClick = { openOverlayPermissionSettings(context) },
                                )
                            } else if (!uiState.isOverlayActive) {
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = stringResource(R.string.autoclicker_action_show_overlay),
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    onClick = { viewModel.dispatch(AutoClickerAction.StartOverlay) },
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    TextButton(
                                        modifier = Modifier.weight(1f),
                                        text = stringResource(
                                            if (uiState.isRunning) {
                                                R.string.autoclicker_action_pause
                                            } else {
                                                R.string.autoclicker_action_start
                                            },
                                        ),
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        onClick = { viewModel.dispatch(AutoClickerAction.ToggleClicking) },
                                    )
                                    TextButton(
                                        modifier = Modifier.weight(1f),
                                        text = stringResource(R.string.autoclicker_action_close_overlay),
                                        onClick = { viewModel.dispatch(AutoClickerAction.StopOverlay) },
                                    )
                                }
                            }
                        }
                    }
                }

                uiState.lastError?.let { error ->
                    item {
                        WarningCard(
                            isDark = InstallerTheme.isDark,
                            message = miuixAutoClickerErrorText(error),
                        )
                    }
                }

                item {
                    SmallTitle(text = stringResource(R.string.autoclicker_requirements_title))
                    Card(modifier = Modifier.fillMaxWidth()) {
                        BasicComponent(
                            title = stringResource(R.string.autoclicker_req_root_title),
                            summary = when (uiState.isRootAvailable) {
                                true -> stringResource(R.string.autoclicker_req_root_ready)
                                false -> stringResource(R.string.autoclicker_req_root_missing)
                                null -> stringResource(R.string.autoclicker_req_checking)
                            },
                            onClick = { viewModel.dispatch(AutoClickerAction.RefreshEnvironment(probeRoot = true)) },
                        )
                        BasicComponent(
                            title = stringResource(R.string.autoclicker_req_overlay_title),
                            summary = stringResource(
                                if (uiState.hasOverlayPermission) {
                                    R.string.autoclicker_req_overlay_ready
                                } else {
                                    R.string.autoclicker_req_overlay_missing
                                },
                            ),
                            onClick = { openOverlayPermissionSettings(context) },
                        )
                    }
                }

                item {
                    SmallTitle(text = stringResource(R.string.autoclicker_settings_title))
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.autoclicker_initial_mode_label),
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.Medium,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TextButton(
                                    modifier = Modifier.weight(1f),
                                    text = stringResource(R.string.autoclicker_mode_tap),
                                    colors = if (uiState.config.initialTargetType == AutoClickerTargetType.TAP) {
                                        ButtonDefaults.textButtonColorsPrimary()
                                    } else {
                                        ButtonDefaults.textButtonColors()
                                    },
                                    onClick = {
                                        viewModel.dispatch(
                                            AutoClickerAction.SelectInitialTargetType(AutoClickerTargetType.TAP),
                                        )
                                    },
                                )
                                TextButton(
                                    modifier = Modifier.weight(1f),
                                    text = stringResource(R.string.autoclicker_mode_swipe),
                                    colors = if (uiState.config.initialTargetType == AutoClickerTargetType.SWIPE) {
                                        ButtonDefaults.textButtonColorsPrimary()
                                    } else {
                                        ButtonDefaults.textButtonColors()
                                    },
                                    onClick = {
                                        viewModel.dispatch(
                                            AutoClickerAction.SelectInitialTargetType(AutoClickerTargetType.SWIPE),
                                        )
                                    },
                                )
                            }

                            Text(
                                text = stringResource(R.string.autoclicker_interval_label, uiState.config.intervalMs),
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.Medium,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val presets = listOf(
                                    AutoClickerSpeedPreset.FAST to R.string.autoclicker_preset_fast,
                                    AutoClickerSpeedPreset.NORMAL to R.string.autoclicker_preset_normal,
                                    AutoClickerSpeedPreset.SLOW to R.string.autoclicker_preset_slow,
                                )
                                presets.forEach { (preset, labelRes) ->
                                    TextButton(
                                        modifier = Modifier.weight(1f),
                                        text = stringResource(labelRes),
                                        colors = if (uiState.speedPreset == preset) {
                                            ButtonDefaults.textButtonColorsPrimary()
                                        } else {
                                            ButtonDefaults.textButtonColors()
                                        },
                                        onClick = { viewModel.dispatch(AutoClickerAction.SelectSpeedPreset(preset)) },
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TextButton(
                                    modifier = Modifier.weight(1f),
                                    text = "-50 ms",
                                    enabled = uiState.config.intervalMs > AutoClickerDefaults.MIN_INTERVAL_MS,
                                    onClick = {
                                        viewModel.dispatch(
                                            AutoClickerAction.UpdateCustomInterval(uiState.config.intervalMs - 50L),
                                        )
                                    },
                                )
                                TextButton(
                                    modifier = Modifier.weight(1f),
                                    text = "+50 ms",
                                    enabled = uiState.config.intervalMs < AutoClickerDefaults.MAX_INTERVAL_MS,
                                    onClick = {
                                        viewModel.dispatch(
                                            AutoClickerAction.UpdateCustomInterval(uiState.config.intervalMs + 50L),
                                        )
                                    },
                                )
                            }

                            Text(
                                text = stringResource(
                                    R.string.autoclicker_swipe_duration_label,
                                    uiState.config.swipeDurationMs,
                                ),
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.Medium,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val swipePresets = listOf(
                                    AutoClickerSwipePreset.FAST to R.string.autoclicker_preset_fast,
                                    AutoClickerSwipePreset.NORMAL to R.string.autoclicker_preset_normal,
                                    AutoClickerSwipePreset.SLOW to R.string.autoclicker_preset_slow,
                                )
                                swipePresets.forEach { (preset, labelRes) ->
                                    TextButton(
                                        modifier = Modifier.weight(1f),
                                        text = stringResource(labelRes),
                                        colors = if (uiState.swipePreset == preset) {
                                            ButtonDefaults.textButtonColorsPrimary()
                                        } else {
                                            ButtonDefaults.textButtonColors()
                                        },
                                        onClick = { viewModel.dispatch(AutoClickerAction.SelectSwipePreset(preset)) },
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TextButton(
                                    modifier = Modifier.weight(1f),
                                    text = "-50 ms",
                                    enabled = uiState.config.swipeDurationMs > AutoClickerDefaults.MIN_SWIPE_DURATION_MS,
                                    onClick = {
                                        viewModel.dispatch(
                                            AutoClickerAction.UpdateCustomSwipeDuration(
                                                uiState.config.swipeDurationMs - 50L,
                                            ),
                                        )
                                    },
                                )
                                TextButton(
                                    modifier = Modifier.weight(1f),
                                    text = "+50 ms",
                                    enabled = uiState.config.swipeDurationMs < AutoClickerDefaults.MAX_SWIPE_DURATION_MS,
                                    onClick = {
                                        viewModel.dispatch(
                                            AutoClickerAction.UpdateCustomSwipeDuration(
                                                uiState.config.swipeDurationMs + 50L,
                                            ),
                                        )
                                    },
                                )
                            }

                            Text(
                                text = if (uiState.config.maxClicks <= 0) {
                                    stringResource(R.string.autoclicker_limit_unlimited_label)
                                } else {
                                    stringResource(R.string.autoclicker_limit_count_label, uiState.config.maxClicks)
                                },
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.Medium,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(0, 50, 100, 500).forEach { limit ->
                                    TextButton(
                                        modifier = Modifier.weight(1f),
                                        text = if (limit == 0) {
                                            stringResource(R.string.autoclicker_limit_unlimited_short)
                                        } else {
                                            limit.toString()
                                        },
                                        colors = if (uiState.config.maxClicks == limit) {
                                            ButtonDefaults.textButtonColorsPrimary()
                                        } else {
                                            ButtonDefaults.textButtonColors()
                                        },
                                        onClick = { viewModel.dispatch(AutoClickerAction.UpdateMaxClicks(limit)) },
                                    )
                                }
                            }
                        }

                        SwitchPreference(
                            title = stringResource(R.string.autoclicker_jitter_title),
                            summary = stringResource(R.string.autoclicker_jitter_desc),
                            checked = uiState.config.jitterEnabled,
                            onCheckedChange = { viewModel.dispatch(AutoClickerAction.SetJitterEnabled(it)) },
                        )
                    }
                }

                item {
                    SmallTitle(text = stringResource(R.string.autoclicker_guide_title))
                    MiuixSettingsTipCard(text = stringResource(R.string.autoclicker_guide_steps))
                }

                item { Spacer(modifier = Modifier.navigationBarsPadding()) }
            }
        }
    }
}

@Composable
private fun miuixAutoClickerErrorText(error: AutoClickerError): String = when (error) {
    AutoClickerError.OVERLAY_PERMISSION_DENIED -> stringResource(R.string.autoclicker_error_overlay)
    AutoClickerError.ROOT_PERMISSION_DENIED -> stringResource(R.string.autoclicker_error_root)
    AutoClickerError.NO_POINTS -> stringResource(R.string.autoclicker_error_no_points)
    AutoClickerError.ROOT_SHELL_FAILED -> stringResource(R.string.autoclicker_error_shell_failed)
}
