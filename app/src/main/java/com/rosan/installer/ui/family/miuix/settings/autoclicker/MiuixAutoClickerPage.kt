// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.ui.family.miuix.settings.autoclicker

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosan.installer.R
import com.rosan.installer.domain.autoclicker.AutoClickerDefaults
import com.rosan.installer.domain.autoclicker.AutoClickerError
import com.rosan.installer.domain.autoclicker.AutoClickerSpeedPreset
import com.rosan.installer.domain.autoclicker.AutoClickerSwipePreset
import com.rosan.installer.domain.autoclicker.AutoClickerTargetApp
import com.rosan.installer.domain.autoclicker.AutoClickerTargetType
import com.rosan.installer.domain.autoclicker.buildDefaultScriptName
import com.rosan.installer.ui.family.miuix.widgets.InstallerMiuixTopAppBar
import com.rosan.installer.ui.family.miuix.widgets.installerMiuixTopBarScroll
import com.rosan.installer.ui.feature.settings.autoclicker.AutoClickerAction
import com.rosan.installer.ui.feature.settings.autoclicker.AutoClickerViewModel
import com.rosan.installer.ui.feature.settings.autoclicker.openAutoClickerOverlaySettings
import com.rosan.installer.ui.feature.settings.autoclicker.rememberAppIconBitmap
import com.rosan.installer.ui.miuix.theme.rememberMiuixBlurBackdrop
import com.rosan.installer.ui.miuix.widgets.InstallerMiuixBackdropSurface
import com.rosan.installer.ui.miuix.widgets.MiuixHintTextField
import com.rosan.installer.ui.miuix.widgets.MiuixSettingsTipCard
import com.rosan.installer.ui.miuix.widgets.WarningCard
import com.rosan.installer.ui.theme.InstallerTheme
import com.rosan.installer.ui.util.OnLifecycleEvent
import com.rosan.installer.ui.util.rememberHoistedTextFieldState
import org.koin.androidx.compose.koinViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import top.yukonga.miuix.kmp.window.WindowDialog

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
    val userApps by viewModel.userApps.collectAsStateWithLifecycle()
    val isLoadingApps by viewModel.isLoadingApps.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val isContentScrolled by remember { computedStateOf { listState.canScrollBackward } }
    val scrollBehavior = MiuixScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current
    val backdrop = rememberMiuixBlurBackdrop(enableBlur)

    var showAppPicker by remember { mutableStateOf(false) }
    var showLaunchConfirm by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }

    OnLifecycleEvent(event = Lifecycle.Event.ON_RESUME) {
        viewModel.dispatch(AutoClickerAction.RefreshEnvironment(probeRoot = uiState.isRootAvailable != true))
    }

    MiuixAppPickerDialog(
        show = showAppPicker,
        apps = userApps,
        isLoading = isLoadingApps,
        selectedPackage = uiState.selectedApp?.packageName,
        onSelect = { app ->
            viewModel.dispatch(AutoClickerAction.SelectTargetApp(app))
            showAppPicker = false
        },
        onDismiss = { showAppPicker = false },
    )

    val selectedAppForLaunch = uiState.selectedApp
    MiuixLaunchTargetAppDialog(
        show = showLaunchConfirm && selectedAppForLaunch != null,
        app = selectedAppForLaunch,
        onConfirmLaunch = {
            showLaunchConfirm = false
            viewModel.dispatch(AutoClickerAction.StartOverlayAndLaunchApp)
        },
        onDismiss = { showLaunchConfirm = false },
    )

    val suggestedScriptName = uiState.activeScript?.name
        ?: buildDefaultScriptName(uiState.selectedApp?.label, uiState.savedScripts.size + 1)
    MiuixSaveScriptDialog(
        show = showSaveDialog,
        initialName = suggestedScriptName,
        onSave = { name ->
            val finalName = name.trim().ifEmpty { suggestedScriptName }
            viewModel.dispatch(AutoClickerAction.SaveScript(finalName))
            showSaveDialog = false
            Toast.makeText(
                context,
                context.getString(R.string.autoclicker_script_saved_toast, finalName),
                Toast.LENGTH_SHORT,
            ).show()
        },
        onDismiss = { showSaveDialog = false },
    )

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

                            val selectedApp = uiState.selectedApp
                            if (selectedApp != null) {
                                MiuixSelectedTargetAppRow(
                                    app = selectedApp,
                                    actionLabel = stringResource(
                                        if (uiState.isOverlayActive) {
                                            R.string.autoclicker_action_open_app
                                        } else {
                                            R.string.autoclicker_action_change_app
                                        },
                                    ),
                                    onAction = {
                                        if (uiState.isOverlayActive) {
                                            viewModel.dispatch(AutoClickerAction.LaunchSelectedApp)
                                        } else {
                                            viewModel.dispatch(AutoClickerAction.LoadUserApps)
                                            showAppPicker = true
                                        }
                                    },
                                )
                            }

                            if (!uiState.hasOverlayPermission) {
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = stringResource(R.string.autoclicker_action_grant_overlay),
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    onClick = { openAutoClickerOverlaySettings(context) },
                                )
                            } else if (!uiState.isOverlayActive) {
                                if (selectedApp == null) {
                                    TextButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        text = stringResource(R.string.autoclicker_action_select_app),
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        onClick = {
                                            viewModel.dispatch(AutoClickerAction.LoadUserApps)
                                            showAppPicker = true
                                        },
                                    )
                                } else {
                                    TextButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        text = stringResource(R.string.autoclicker_action_start),
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        onClick = { showLaunchConfirm = true },
                                    )
                                }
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
                        val baseMessage = miuixAutoClickerErrorText(error)
                        val detail = uiState.lastErrorDetail
                        WarningCard(
                            isDark = InstallerTheme.isDark,
                            message = if (!detail.isNullOrBlank()) "$baseMessage\n$detail" else baseMessage,
                        )
                    }
                }

                item {
                    SmallTitle(text = stringResource(R.string.autoclicker_scripts_title))
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                text = stringResource(R.string.autoclicker_script_save_dialog_title),
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                onClick = { showSaveDialog = true },
                            )
                            if (uiState.savedScripts.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.autoclicker_scripts_empty),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            } else {
                                uiState.savedScripts.forEach { script ->
                                    val isActive = script.id == uiState.activeScriptId
                                    val summaryParts = buildList {
                                        script.targetApp?.label?.takeIf { it.isNotBlank() }?.let { add(it) }
                                        add(
                                            stringResource(
                                                R.string.autoclicker_script_summary,
                                                script.config.points.size,
                                                script.config.intervalMs,
                                            ),
                                        )
                                    }.joinToString(" · ")

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f))
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = script.name,
                                                style = MiuixTheme.textStyles.body1,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (isActive) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.autoclicker_scripts_active_badge),
                                                        style = MiuixTheme.textStyles.footnote1,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MiuixTheme.colorScheme.primary,
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = summaryParts,
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            TextButton(
                                                modifier = Modifier.weight(1f),
                                                text = stringResource(R.string.autoclicker_scripts_load_action),
                                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                                onClick = {
                                                    viewModel.dispatch(AutoClickerAction.LoadScript(script.id))
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.autoclicker_script_loaded_toast, script.name),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                },
                                            )
                                            TextButton(
                                                modifier = Modifier.weight(1f),
                                                text = stringResource(R.string.autoclicker_scripts_delete_action),
                                                onClick = { viewModel.dispatch(AutoClickerAction.DeleteScript(script.id)) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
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
                            onClick = { openAutoClickerOverlaySettings(context) },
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
private fun MiuixSelectedTargetAppRow(
    app: AutoClickerTargetApp,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val iconBitmap = rememberAppIconBitmap(app.packageName)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (iconBitmap != null) {
            Image(
                bitmap = iconBitmap,
                contentDescription = app.label,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = app.packageName,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(
            text = actionLabel,
            onClick = onAction,
        )
    }
}

@Composable
private fun MiuixAppPickerDialog(
    show: Boolean,
    apps: List<AutoClickerTargetApp>,
    isLoading: Boolean,
    selectedPackage: String?,
    onSelect: (AutoClickerTargetApp) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember(show) { mutableStateOf("") }
    val searchState = rememberHoistedTextFieldState(query) { query = it }
    val filtered = remember(apps, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            apps
        } else {
            apps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
    }

    WindowDialog(
        show = show,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.autoclicker_app_picker_title),
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MiuixHintTextField(
                    state = searchState,
                    labelText = stringResource(R.string.autoclicker_app_picker_search),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        InfiniteProgressIndicator()
                    }
                } else if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.autoclicker_app_picker_empty),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            val iconBitmap = rememberAppIconBitmap(app.packageName)
                            val isSelected = app.packageName == selectedPackage
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) {
                                            MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                                        } else {
                                            Color.Transparent
                                        },
                                    )
                                    .clickable { onSelect(app) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (iconBitmap != null) {
                                    Image(
                                        bitmap = iconBitmap,
                                        contentDescription = app.label,
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(8.dp)),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        style = MiuixTheme.textStyles.body1,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = app.packageName,
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(R.string.close),
                    onClick = onDismiss,
                )
            }
        },
    )
}

@Composable
private fun MiuixLaunchTargetAppDialog(
    show: Boolean,
    app: AutoClickerTargetApp?,
    onConfirmLaunch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val label = app?.label.orEmpty()
    WindowDialog(
        show = show,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.autoclicker_launch_dialog_title, label),
        content = {
            Column {
                Text(
                    text = stringResource(R.string.autoclicker_launch_dialog_message, label),
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        text = stringResource(R.string.cancel),
                        onClick = onDismiss,
                    )
                    TextButton(
                        modifier = Modifier.weight(1f),
                        text = stringResource(R.string.autoclicker_action_launch_app),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = onConfirmLaunch,
                    )
                }
            }
        },
    )
}

@Composable
private fun MiuixSaveScriptDialog(
    show: Boolean,
    initialName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(show, initialName) { mutableStateOf(initialName) }
    val nameState = rememberHoistedTextFieldState(name) { name = it }

    WindowDialog(
        show = show,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.autoclicker_script_save_dialog_title),
        content = {
            Column {
                MiuixHintTextField(
                    state = nameState,
                    labelText = stringResource(R.string.autoclicker_script_name_hint),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        text = stringResource(R.string.cancel),
                        onClick = onDismiss,
                    )
                    TextButton(
                        modifier = Modifier.weight(1f),
                        text = stringResource(R.string.autoclicker_scripts_save_action),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        enabled = name.isNotBlank(),
                        onClick = { onSave(name) },
                    )
                }
            }
        },
    )
}

@Composable
private fun miuixAutoClickerErrorText(error: AutoClickerError): String = when (error) {
    AutoClickerError.OVERLAY_PERMISSION_DENIED -> stringResource(R.string.autoclicker_error_overlay)
    AutoClickerError.ROOT_PERMISSION_DENIED -> stringResource(R.string.autoclicker_error_root)
    AutoClickerError.NO_POINTS -> stringResource(R.string.autoclicker_error_no_points)
    AutoClickerError.ROOT_SHELL_FAILED -> stringResource(R.string.autoclicker_error_shell_failed)
}
