// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
@file:OptIn(ExperimentalMaterial3Api::class)

package com.rosan.installer.ui.family.md3.settings.autoclicker

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosan.installer.R
import com.rosan.installer.domain.autoclicker.AutoClickerDefaults
import com.rosan.installer.domain.autoclicker.AutoClickerError
import com.rosan.installer.domain.autoclicker.AutoClickerScript
import com.rosan.installer.domain.autoclicker.AutoClickerSpeedPreset
import com.rosan.installer.domain.autoclicker.AutoClickerSwipePreset
import com.rosan.installer.domain.autoclicker.AutoClickerTargetApp
import com.rosan.installer.domain.autoclicker.AutoClickerTargetType
import com.rosan.installer.domain.autoclicker.buildDefaultScriptName
import com.rosan.installer.ui.core.icons.AppIcons
import com.rosan.installer.ui.feature.settings.autoclicker.AutoClickerAction
import com.rosan.installer.ui.feature.settings.autoclicker.AutoClickerViewModel
import com.rosan.installer.ui.feature.settings.autoclicker.openAutoClickerOverlaySettings
import com.rosan.installer.ui.feature.settings.autoclicker.rememberAppIconBitmap
import com.rosan.installer.ui.md3.theme.getMaterial3AppBarColor
import com.rosan.installer.ui.md3.theme.installerMaterial3BlurEffect
import com.rosan.installer.ui.md3.theme.rememberMaterial3BlurBackdrop
import com.rosan.installer.ui.util.OnLifecycleEvent
import org.koin.androidx.compose.koinViewModel
import top.yukonga.miuix.kmp.blur.layerBackdrop

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AutoClickerPage(
    useBlur: Boolean,
    title: String,
    outerPadding: PaddingValues = PaddingValues(0.dp),
    viewModel: AutoClickerViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val userApps by viewModel.userApps.collectAsStateWithLifecycle()
    val isLoadingApps by viewModel.isLoadingApps.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val backdrop = rememberMaterial3BlurBackdrop(useBlur)

    var showAppPicker by remember { mutableStateOf(false) }
    var showLaunchConfirm by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }

    OnLifecycleEvent(event = Lifecycle.Event.ON_RESUME) {
        viewModel.dispatch(AutoClickerAction.RefreshEnvironment(probeRoot = uiState.isRootAvailable != true))
    }

    if (showAppPicker) {
        AppPickerDialog(
            apps = userApps,
            isLoading = isLoadingApps,
            selectedPackage = uiState.selectedApp?.packageName,
            onSelect = { app ->
                viewModel.dispatch(AutoClickerAction.SelectTargetApp(app))
                showAppPicker = false
            },
            onDismiss = { showAppPicker = false },
        )
    }

    val selectedAppForLaunch = uiState.selectedApp
    if (showLaunchConfirm && selectedAppForLaunch != null) {
        LaunchTargetAppDialog(
            app = selectedAppForLaunch,
            onConfirmLaunch = {
                showLaunchConfirm = false
                viewModel.dispatch(AutoClickerAction.StartOverlayAndLaunchApp)
            },
            onDismiss = { showLaunchConfirm = false },
        )
    }

    if (showSaveDialog) {
        val suggestedName = uiState.activeScript?.name
            ?: buildDefaultScriptName(uiState.selectedApp?.label, uiState.savedScripts.size + 1)
        SaveScriptDialog(
            initialName = suggestedName,
            onSave = { name ->
                val finalName = name.trim().ifEmpty { suggestedName }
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
    }

    Scaffold(
        modifier = Modifier
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            LargeFlexibleTopAppBar(
                modifier = Modifier.installerMaterial3BlurEffect(backdrop),
                title = {
                    Text(
                        text = title,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = backdrop.getMaterial3AppBarColor(),
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    scrolledContainerColor = backdrop.getMaterial3AppBarColor(),
                ),
            )
        },
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(backdrop?.let { Modifier.layerBackdrop(it) } ?: Modifier),
            contentPadding = PaddingValues(16.dp) + paddingValues + outerPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                HeroControlCard(
                    isOverlayActive = uiState.isOverlayActive,
                    isRunning = uiState.isRunning,
                    hasOverlayPermission = uiState.hasOverlayPermission,
                    selectedApp = uiState.selectedApp,
                    clickCount = uiState.clickCount,
                    pointCount = uiState.config.points.size,
                    onRequestOverlayPermission = { openAutoClickerOverlaySettings(context) },
                    onOpenAppPicker = {
                        viewModel.dispatch(AutoClickerAction.LoadUserApps)
                        showAppPicker = true
                    },
                    onRequestLaunchSelectedApp = { showLaunchConfirm = true },
                    onOpenSelectedApp = { viewModel.dispatch(AutoClickerAction.LaunchSelectedApp) },
                    onStopOverlay = { viewModel.dispatch(AutoClickerAction.StopOverlay) },
                    onToggleClicking = { viewModel.dispatch(AutoClickerAction.ToggleClicking) },
                )
            }

            uiState.lastError?.let { error ->
                item {
                    ErrorBannerCard(
                        error = error,
                        detail = uiState.lastErrorDetail,
                        onDismiss = { viewModel.dispatch(AutoClickerAction.ClearError) },
                    )
                }
            }

            item {
                SavedScriptsCard(
                    scripts = uiState.savedScripts,
                    activeScriptId = uiState.activeScriptId,
                    onSaveClick = { showSaveDialog = true },
                    onLoadScript = { script ->
                        viewModel.dispatch(AutoClickerAction.LoadScript(script.id))
                        Toast.makeText(
                            context,
                            context.getString(R.string.autoclicker_script_loaded_toast, script.name),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    onDeleteScript = { script ->
                        viewModel.dispatch(AutoClickerAction.DeleteScript(script.id))
                    },
                )
            }

            item {
                EnvironmentStatusCard(
                    isRootAvailable = uiState.isRootAvailable,
                    hasOverlayPermission = uiState.hasOverlayPermission,
                    onRecheckRoot = { viewModel.dispatch(AutoClickerAction.RefreshEnvironment(probeRoot = true)) },
                    onOpenOverlaySettings = { openAutoClickerOverlaySettings(context) },
                )
            }

            item {
                SpeedSettingsCard(
                    initialTargetType = uiState.config.initialTargetType,
                    intervalMs = uiState.config.intervalMs,
                    activePreset = uiState.speedPreset,
                    swipeDurationMs = uiState.config.swipeDurationMs,
                    activeSwipePreset = uiState.swipePreset,
                    maxClicks = uiState.config.maxClicks,
                    jitterEnabled = uiState.config.jitterEnabled,
                    onSelectInitialTargetType = { viewModel.dispatch(AutoClickerAction.SelectInitialTargetType(it)) },
                    onSelectPreset = { viewModel.dispatch(AutoClickerAction.SelectSpeedPreset(it)) },
                    onStepInterval = { delta ->
                        viewModel.dispatch(
                            AutoClickerAction.UpdateCustomInterval(uiState.config.intervalMs + delta),
                        )
                    },
                    onSelectSwipePreset = { viewModel.dispatch(AutoClickerAction.SelectSwipePreset(it)) },
                    onStepSwipeDuration = { delta ->
                        viewModel.dispatch(
                            AutoClickerAction.UpdateCustomSwipeDuration(uiState.config.swipeDurationMs + delta),
                        )
                    },
                    onSelectMaxClicks = { viewModel.dispatch(AutoClickerAction.UpdateMaxClicks(it)) },
                    onToggleJitter = { viewModel.dispatch(AutoClickerAction.SetJitterEnabled(it)) },
                )
            }

            item {
                BeginnerGuideCard()
            }
        }
    }
}

@Composable
private fun HeroControlCard(
    isOverlayActive: Boolean,
    isRunning: Boolean,
    hasOverlayPermission: Boolean,
    selectedApp: AutoClickerTargetApp?,
    clickCount: Long,
    pointCount: Int,
    onRequestOverlayPermission: () -> Unit,
    onOpenAppPicker: () -> Unit,
    onRequestLaunchSelectedApp: () -> Unit,
    onOpenSelectedApp: () -> Unit,
    onStopOverlay: () -> Unit,
    onToggleClicking: () -> Unit,
) {
    val containerColor = when {
        isRunning -> MaterialTheme.colorScheme.primaryContainer
        isOverlayActive -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceBright
    }
    val contentColor = when {
        isRunning -> MaterialTheme.colorScheme.onPrimaryContainer
        isOverlayActive -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    ElevatedCard(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = AppIcons.PressInstallBackground,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            isRunning -> stringResource(R.string.autoclicker_status_running)
                            isOverlayActive -> stringResource(R.string.autoclicker_status_overlay_ready)
                            else -> stringResource(R.string.autoclicker_status_idle)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                    )
                    Text(
                        text = if (isOverlayActive) {
                            stringResource(R.string.autoclicker_live_stats, pointCount.coerceAtLeast(1), clickCount)
                        } else {
                            stringResource(R.string.autoclicker_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.85f),
                    )
                }
            }

            if (selectedApp != null) {
                SelectedTargetAppRow(
                    app = selectedApp,
                    actionLabel = stringResource(
                        if (isOverlayActive) {
                            R.string.autoclicker_action_open_app
                        } else {
                            R.string.autoclicker_action_change_app
                        },
                    ),
                    onAction = if (isOverlayActive) onOpenSelectedApp else onOpenAppPicker,
                )
            }

            if (!hasOverlayPermission) {
                Button(
                    onClick = onRequestOverlayPermission,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.autoclicker_action_grant_overlay))
                }
            } else if (!isOverlayActive) {
                if (selectedApp == null) {
                    Button(
                        onClick = onOpenAppPicker,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.autoclicker_action_select_app))
                    }
                } else {
                    Button(
                        onClick = onRequestLaunchSelectedApp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.autoclicker_action_start))
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onToggleClicking,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            stringResource(
                                if (isRunning) {
                                    R.string.autoclicker_action_pause
                                } else {
                                    R.string.autoclicker_action_start
                                },
                            ),
                        )
                    }
                    OutlinedButton(
                        onClick = onStopOverlay,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text(stringResource(R.string.autoclicker_action_close_overlay))
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedTargetAppRow(
    app: AutoClickerTargetApp,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val iconBitmap = rememberAppIconBitmap(app.packageName)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = app.label,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Icon(
                    imageVector = AppIcons.InstallSource,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun SavedScriptsCard(
    scripts: List<AutoClickerScript>,
    activeScriptId: String?,
    onSaveClick: () -> Unit,
    onLoadScript: (AutoClickerScript) -> Unit,
    onDeleteScript: (AutoClickerScript) -> Unit,
) {
    ElevatedCard(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
        shape = RoundedCornerShape(20.dp),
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
                    text = stringResource(R.string.autoclicker_scripts_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                FilledTonalButton(onClick = onSaveClick) {
                    Text(stringResource(R.string.autoclicker_scripts_save_action))
                }
            }

            if (scripts.isEmpty()) {
                Text(
                    text = stringResource(R.string.autoclicker_scripts_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                scripts.forEachIndexed { idx, script ->
                    if (idx > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                    val isActive = script.id == activeScriptId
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = script.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isActive) {
                                    StatusChip(
                                        text = stringResource(R.string.autoclicker_scripts_active_badge),
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                            Text(
                                text = summaryParts,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FilledTonalButton(onClick = { onLoadScript(script) }) {
                            Text(stringResource(R.string.autoclicker_scripts_load_action))
                        }
                        OutlinedButton(
                            onClick = { onDeleteScript(script) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text(stringResource(R.string.autoclicker_scripts_delete_action))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppPickerDialog(
    apps: List<AutoClickerTargetApp>,
    isLoading: Boolean,
    selectedPackage: String?,
    onSelect: (AutoClickerTargetApp) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.autoclicker_app_picker_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.autoclicker_app_picker_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.autoclicker_app_picker_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            val iconBitmap = rememberAppIconBitmap(app.packageName)
                            val isSelected = app.packageName == selectedPackage
                            Surface(
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    Color.Transparent
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelect(app) },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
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
                                    } else {
                                        Icon(
                                            imageVector = AppIcons.InstallSource,
                                            contentDescription = null,
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = app.packageName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
private fun LaunchTargetAppDialog(
    app: AutoClickerTargetApp,
    onConfirmLaunch: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.autoclicker_launch_dialog_title, app.label)) },
        text = { Text(stringResource(R.string.autoclicker_launch_dialog_message, app.label)) },
        confirmButton = {
            Button(onClick = onConfirmLaunch) {
                Text(stringResource(R.string.autoclicker_action_launch_app))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun SaveScriptDialog(
    initialName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var scriptName by remember(initialName) { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.autoclicker_script_save_dialog_title)) },
        text = {
            OutlinedTextField(
                value = scriptName,
                onValueChange = { scriptName = it },
                label = { Text(stringResource(R.string.autoclicker_script_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(scriptName) },
                enabled = scriptName.isNotBlank(),
            ) {
                Text(stringResource(R.string.autoclicker_scripts_save_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun ErrorBannerCard(
    error: AutoClickerError,
    detail: String?,
    onDismiss: () -> Unit,
) {
    ElevatedCard(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = autoClickerErrorText(error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                if (!detail.isNullOrBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                    )
                }
            }
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    }
}

@Composable
private fun EnvironmentStatusCard(
    isRootAvailable: Boolean?,
    hasOverlayPermission: Boolean,
    onRecheckRoot: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
) {
    ElevatedCard(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.autoclicker_requirements_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                StatusChip(
                    text = stringResource(R.string.autoclicker_no_accessibility_badge),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.autoclicker_req_root_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = when (isRootAvailable) {
                            true -> stringResource(R.string.autoclicker_req_root_ready)
                            false -> stringResource(R.string.autoclicker_req_root_missing)
                            null -> stringResource(R.string.autoclicker_req_checking)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isRootAvailable != true) {
                    FilledTonalButton(onClick = onRecheckRoot) {
                        Text(stringResource(R.string.retry))
                    }
                } else {
                    Icon(
                        imageVector = AppIcons.Active,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.autoclicker_req_overlay_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = stringResource(
                            if (hasOverlayPermission) {
                                R.string.autoclicker_req_overlay_ready
                            } else {
                                R.string.autoclicker_req_overlay_missing
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!hasOverlayPermission) {
                    FilledTonalButton(onClick = onOpenOverlaySettings) {
                        Text(stringResource(R.string.autoclicker_action_allow))
                    }
                } else {
                    Icon(
                        imageVector = AppIcons.Active,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedSettingsCard(
    initialTargetType: AutoClickerTargetType,
    intervalMs: Long,
    activePreset: AutoClickerSpeedPreset,
    swipeDurationMs: Long,
    activeSwipePreset: AutoClickerSwipePreset,
    maxClicks: Int,
    jitterEnabled: Boolean,
    onSelectInitialTargetType: (AutoClickerTargetType) -> Unit,
    onSelectPreset: (AutoClickerSpeedPreset) -> Unit,
    onStepInterval: (Long) -> Unit,
    onSelectSwipePreset: (AutoClickerSwipePreset) -> Unit,
    onStepSwipeDuration: (Long) -> Unit,
    onSelectMaxClicks: (Int) -> Unit,
    onToggleJitter: (Boolean) -> Unit,
) {
    ElevatedCard(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.autoclicker_settings_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            Text(
                text = stringResource(R.string.autoclicker_initial_mode_label),
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = initialTargetType == AutoClickerTargetType.TAP,
                    onClick = { onSelectInitialTargetType(AutoClickerTargetType.TAP) },
                    label = { Text(stringResource(R.string.autoclicker_mode_tap)) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = initialTargetType == AutoClickerTargetType.SWIPE,
                    onClick = { onSelectInitialTargetType(AutoClickerTargetType.SWIPE) },
                    label = { Text(stringResource(R.string.autoclicker_mode_swipe)) },
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = stringResource(R.string.autoclicker_interval_label, intervalMs),
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = activePreset == AutoClickerSpeedPreset.FAST,
                    onClick = { onSelectPreset(AutoClickerSpeedPreset.FAST) },
                    label = { Text(stringResource(R.string.autoclicker_preset_fast)) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = activePreset == AutoClickerSpeedPreset.NORMAL,
                    onClick = { onSelectPreset(AutoClickerSpeedPreset.NORMAL) },
                    label = { Text(stringResource(R.string.autoclicker_preset_normal)) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = activePreset == AutoClickerSpeedPreset.SLOW,
                    onClick = { onSelectPreset(AutoClickerSpeedPreset.SLOW) },
                    label = { Text(stringResource(R.string.autoclicker_preset_slow)) },
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onStepInterval(-50L) },
                    enabled = intervalMs > AutoClickerDefaults.MIN_INTERVAL_MS,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("-50 ms")
                }
                OutlinedButton(
                    onClick = { onStepInterval(50L) },
                    enabled = intervalMs < AutoClickerDefaults.MAX_INTERVAL_MS,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("+50 ms")
                }
            }

            Text(
                text = stringResource(R.string.autoclicker_swipe_duration_label, swipeDurationMs),
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = activeSwipePreset == AutoClickerSwipePreset.FAST,
                    onClick = { onSelectSwipePreset(AutoClickerSwipePreset.FAST) },
                    label = { Text(stringResource(R.string.autoclicker_preset_fast)) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = activeSwipePreset == AutoClickerSwipePreset.NORMAL,
                    onClick = { onSelectSwipePreset(AutoClickerSwipePreset.NORMAL) },
                    label = { Text(stringResource(R.string.autoclicker_preset_normal)) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = activeSwipePreset == AutoClickerSwipePreset.SLOW,
                    onClick = { onSelectSwipePreset(AutoClickerSwipePreset.SLOW) },
                    label = { Text(stringResource(R.string.autoclicker_preset_slow)) },
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onStepSwipeDuration(-50L) },
                    enabled = swipeDurationMs > AutoClickerDefaults.MIN_SWIPE_DURATION_MS,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("-50 ms")
                }
                OutlinedButton(
                    onClick = { onStepSwipeDuration(50L) },
                    enabled = swipeDurationMs < AutoClickerDefaults.MAX_SWIPE_DURATION_MS,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("+50 ms")
                }
            }

            Text(
                text = if (maxClicks <= 0) {
                    stringResource(R.string.autoclicker_limit_unlimited_label)
                } else {
                    stringResource(R.string.autoclicker_limit_count_label, maxClicks)
                },
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val limitOptions = listOf(0, 50, 100, 500)
                limitOptions.forEach { limit ->
                    FilterChip(
                        selected = maxClicks == limit,
                        onClick = { onSelectMaxClicks(limit) },
                        label = {
                            Text(
                                if (limit == 0) {
                                    stringResource(R.string.autoclicker_limit_unlimited_short)
                                } else {
                                    limit.toString()
                                },
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.autoclicker_jitter_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = stringResource(R.string.autoclicker_jitter_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = jitterEnabled,
                    onCheckedChange = onToggleJitter,
                )
            }
        }
    }
}

@Composable
private fun BeginnerGuideCard() {
    ElevatedCard(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.autoclicker_guide_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = stringResource(R.string.autoclicker_guide_steps),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatusChip(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun autoClickerErrorText(error: AutoClickerError): String = when (error) {
    AutoClickerError.OVERLAY_PERMISSION_DENIED -> stringResource(R.string.autoclicker_error_overlay)
    AutoClickerError.ROOT_PERMISSION_DENIED -> stringResource(R.string.autoclicker_error_root)
    AutoClickerError.NO_POINTS -> stringResource(R.string.autoclicker_error_no_points)
    AutoClickerError.ROOT_SHELL_FAILED -> stringResource(R.string.autoclicker_error_shell_failed)
}
