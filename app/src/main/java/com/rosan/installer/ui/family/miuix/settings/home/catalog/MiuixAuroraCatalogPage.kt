// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.ui.family.miuix.settings.home.catalog

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosan.installer.R
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogErrorType
import com.rosan.installer.domain.aurora.catalog.AuroraDownloadState
import com.rosan.installer.domain.aurora.catalog.DeviceEnvironmentSnapshot
import com.rosan.installer.domain.aurora.catalog.ModuleCompatibilityStatus
import com.rosan.installer.domain.aurora.catalog.RootModuleCompatibilityTier
import com.rosan.installer.domain.aurora.catalog.RootModuleInstallStatus
import com.rosan.installer.domain.aurora.catalog.SignatureVerificationStatus
import com.rosan.installer.domain.aurora.catalog.TargetCompatibilityStatus
import com.rosan.installer.domain.settings.model.config.Authorizer
import com.rosan.installer.domain.settings.model.preferences.RootMode
import com.rosan.installer.ui.core.icons.AppIcons
import com.rosan.installer.ui.family.miuix.widgets.InstallerMiuixBackButton
import com.rosan.installer.ui.family.miuix.widgets.InstallerMiuixTopAppBar
import com.rosan.installer.ui.family.miuix.widgets.installerMiuixTopBarScroll
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraCatalogAction
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraCatalogEvent
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraCatalogInstallLauncher
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraCatalogViewModel
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraModuleUiItem
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraRootModuleUiItem
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraTargetUiItem
import com.rosan.installer.ui.feature.settings.home.catalog.formatCatalogByteSize
import com.rosan.installer.ui.miuix.theme.rememberMiuixBlurBackdrop
import com.rosan.installer.ui.miuix.widgets.InstallerMiuixBackdropSurface
import com.rosan.installer.ui.miuix.widgets.MiuixSettingsTipCard
import com.rosan.installer.ui.miuix.widgets.ProgressButton
import com.rosan.installer.ui.miuix.widgets.ProgressButtonDefaults
import com.rosan.installer.ui.miuix.widgets.WarningCard
import com.rosan.installer.ui.navigation.LocalNavigator
import com.rosan.installer.ui.navigation.Route
import com.rosan.installer.ui.theme.InstallerTheme
import com.rosan.installer.ui.util.OnLifecycleEvent
import java.util.Locale
import org.koin.androidx.compose.koinViewModel
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.isDynamicColor
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun MiuixAuroraCatalogPage(
    useBlur: Boolean,
    viewModel: AuroraCatalogViewModel = koinViewModel(),
) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = MiuixScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current
    val horizontalSafeInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
    val backdrop = rememberMiuixBlurBackdrop(useBlur)

    OnLifecycleEvent(event = Lifecycle.Event.ON_RESUME) {
        viewModel.dispatch(AuroraCatalogAction.RefreshInstalledStatuses)
    }

    @SuppressLint("LocalContextGetResourceValueCall")
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is AuroraCatalogEvent.LaunchInstaller -> {
                    val launched = AuroraCatalogInstallLauncher.launchInstaller(
                        context = context,
                        filePath = event.filePath,
                        format = event.format,
                    )
                    if (!launched) {
                        val _ = snackbarHostState.showSnackbar(
                            context.getString(R.string.aurora_catalog_launch_failed),
                        )
                    }
                }

                is AuroraCatalogEvent.ShowMessage -> {
                    val message = if (event.arg != null) {
                        context.getString(event.messageResId, event.arg)
                    } else {
                        context.getString(event.messageResId)
                    }
                    val _ = snackbarHostState.showSnackbar(message)
                }
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(state = snackbarHostState) },
        topBar = {
            InstallerMiuixTopAppBar(
                backdrop = backdrop,
                title = stringResource(R.string.aurora_catalog_title),
                navigationIcon = {
                    InstallerMiuixBackButton(onClick = { navigator.pop() })
                },
                actions = {
                    IconButton(
                        enabled = uiState.isInternetAllowed && !uiState.isLoading,
                        onClick = { viewModel.dispatch(AuroraCatalogAction.LoadCatalog(force = true)) },
                    ) {
                        Icon(
                            imageVector = AppIcons.Retry,
                            contentDescription = stringResource(R.string.aurora_catalog_refresh),
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { paddingValues ->
        InstallerMiuixBackdropSurface(
            backdrop = backdrop,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .installerMiuixTopBarScroll(scrollBehavior),
                contentPadding = PaddingValues(
                    start = horizontalSafeInsets.calculateStartPadding(layoutDirection),
                    top = paddingValues.calculateTopPadding(),
                    end = horizontalSafeInsets.calculateEndPadding(layoutDirection),
                ),
                overscrollEffect = null,
            ) {
                if (!uiState.isInternetAllowed) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.aurora_catalog_internet_disabled_title),
                                    style = MiuixTheme.textStyles.headline2,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(R.string.aurora_catalog_internet_disabled_desc),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = stringResource(R.string.aurora_catalog_open_network_settings),
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    onClick = { navigator.push(Route.Network) },
                                )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.navigationBarsPadding()) }
                    return@LazyColumn
                }

                if (uiState.isLoading && !uiState.hasLoadedContent) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                InfiniteProgressIndicator()
                                Text(
                                    text = stringResource(R.string.aurora_catalog_loading),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.navigationBarsPadding()) }
                    return@LazyColumn
                }

                uiState.error?.let { errorType ->
                    item {
                        Column(modifier = Modifier.padding(horizontal = 12.dp)) {
                            WarningCard(
                                isDark = InstallerTheme.isDark,
                                message = miuixCatalogErrorMessage(errorType) +
                                    (uiState.errorDetail?.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: ""),
                            )
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                text = stringResource(R.string.retry),
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                onClick = { viewModel.dispatch(AuroraCatalogAction.LoadCatalog(force = true)) },
                            )
                        }
                    }
                }

                if (uiState.hasLoadedContent && uiState.signatureMismatchCount > 0) {
                    item {
                        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            WarningCard(
                                isDark = InstallerTheme.isDark,
                                message = stringResource(
                                    R.string.aurora_catalog_signature_alert_title,
                                    uiState.signatureMismatchCount,
                                ) + "\n" + stringResource(R.string.aurora_catalog_signature_mismatch_desc),
                            )
                        }
                    }
                }

                if (uiState.hasLoadedContent) {
                    item {
                        val tipText = buildString {
                            if (uiState.needsDowngradeCount > 0) {
                                append(stringResource(R.string.aurora_catalog_downgrade_alert_title, uiState.needsDowngradeCount))
                                append("\n")
                            }
                            append(stringResource(R.string.aurora_catalog_downgrade_tip_desc))
                            if (uiState.activeAuthorizer != Authorizer.Root) {
                                append("\n")
                                append(stringResource(R.string.aurora_catalog_root_downgrade_note))
                            }
                        }
                        if (uiState.needsDowngradeCount > 0) {
                            Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                                WarningCard(isDark = InstallerTheme.isDark, message = tipText)
                            }
                        } else {
                            MiuixSettingsTipCard(text = tipText)
                        }
                    }
                }

                uiState.moduleItem?.let { moduleItem ->
                    item {
                        SmallTitle(text = stringResource(R.string.aurora_catalog_section_module))
                    }
                    item(key = "miuix_module_${moduleItem.entry.id}") {
                        MiuixModuleCatalogCard(
                            item = moduleItem,
                            onDownloadAndInstall = {
                                viewModel.dispatch(
                                    AuroraCatalogAction.DownloadAndInstall(
                                        itemId = moduleItem.entry.id,
                                        downloadUrl = moduleItem.entry.downloadUrl,
                                        packageName = moduleItem.entry.packageName,
                                        versionName = moduleItem.entry.versionName,
                                        format = moduleItem.entry.format,
                                        sha256 = moduleItem.entry.sha256,
                                    ),
                                )
                            },
                            onDownloadAndSave = {
                                viewModel.dispatch(
                                    AuroraCatalogAction.DownloadAndSave(
                                        itemId = moduleItem.entry.id,
                                        downloadUrl = moduleItem.entry.downloadUrl,
                                        packageName = moduleItem.entry.packageName,
                                        versionName = moduleItem.entry.versionName,
                                        format = moduleItem.entry.format,
                                        sha256 = moduleItem.entry.sha256,
                                    ),
                                )
                            },
                            onCancelDownload = {
                                viewModel.dispatch(AuroraCatalogAction.CancelDownload(moduleItem.entry.id))
                            },
                            onInstallReady = { filePath ->
                                viewModel.dispatch(AuroraCatalogAction.InstallReadyFile(filePath, moduleItem.entry.format))
                            },
                            onSaveReady = { filePath, fileName ->
                                viewModel.dispatch(
                                    AuroraCatalogAction.SaveReadyFile(
                                        itemId = moduleItem.entry.id,
                                        filePath = filePath,
                                        fileName = fileName,
                                    ),
                                )
                            },
                        )
                    }
                }

                if (uiState.targetItems.isNotEmpty()) {
                    item {
                        SmallTitle(text = stringResource(R.string.aurora_catalog_section_targets))
                    }
                    items(
                        items = uiState.targetItems,
                        key = { "miuix_target_${it.entry.id}" },
                    ) { targetItem ->
                        MiuixTargetCatalogCard(
                            item = targetItem,
                            onDownloadAndInstall = {
                                viewModel.dispatch(
                                    AuroraCatalogAction.DownloadAndInstall(
                                        itemId = targetItem.entry.id,
                                        downloadUrl = targetItem.entry.downloadUrl,
                                        packageName = targetItem.entry.packageName,
                                        versionName = targetItem.entry.recommendedVersionName,
                                        format = targetItem.entry.format,
                                        sha256 = targetItem.entry.sha256,
                                    ),
                                )
                            },
                            onDownloadAndSave = {
                                viewModel.dispatch(
                                    AuroraCatalogAction.DownloadAndSave(
                                        itemId = targetItem.entry.id,
                                        downloadUrl = targetItem.entry.downloadUrl,
                                        packageName = targetItem.entry.packageName,
                                        versionName = targetItem.entry.recommendedVersionName,
                                        format = targetItem.entry.format,
                                        sha256 = targetItem.entry.sha256,
                                    ),
                                )
                            },
                            onCancelDownload = {
                                viewModel.dispatch(AuroraCatalogAction.CancelDownload(targetItem.entry.id))
                            },
                            onInstallReady = { filePath ->
                                viewModel.dispatch(AuroraCatalogAction.InstallReadyFile(filePath, targetItem.entry.format))
                            },
                            onSaveReady = { filePath, fileName ->
                                viewModel.dispatch(
                                    AuroraCatalogAction.SaveReadyFile(
                                        itemId = targetItem.entry.id,
                                        filePath = filePath,
                                        fileName = fileName,
                                    ),
                                )
                            },
                        )
                    }
                }

                if (uiState.rootModuleItems.isNotEmpty()) {
                    item {
                        SmallTitle(text = stringResource(R.string.aurora_catalog_section_root_modules))
                    }
                    item(key = "miuix_device_environment_summary") {
                        MiuixDeviceEnvironmentCard(
                            env = uiState.deviceEnvironment,
                            canDirectFlashZip = uiState.canDirectFlashZip,
                            onOpenLabSettings = { navigator.push(Route.Lab) },
                        )
                    }
                    items(
                        items = uiState.rootModuleItems,
                        key = { "miuix_root_module_${it.entry.id}" },
                    ) { rootModuleItem ->
                        val fileKey = rootModuleItem.entry.moduleId.ifBlank { rootModuleItem.entry.id }
                        MiuixRootModuleCatalogCard(
                            item = rootModuleItem,
                            canDirectFlashZip = uiState.canDirectFlashZip,
                            onDownloadAndFlash = {
                                viewModel.dispatch(
                                    AuroraCatalogAction.DownloadAndInstall(
                                        itemId = rootModuleItem.entry.id,
                                        downloadUrl = rootModuleItem.entry.downloadUrl,
                                        packageName = fileKey,
                                        versionName = rootModuleItem.entry.versionName,
                                        format = rootModuleItem.entry.format,
                                        sha256 = rootModuleItem.entry.sha256,
                                    ),
                                )
                            },
                            onDownloadAndSave = {
                                viewModel.dispatch(
                                    AuroraCatalogAction.DownloadAndSave(
                                        itemId = rootModuleItem.entry.id,
                                        downloadUrl = rootModuleItem.entry.downloadUrl,
                                        packageName = fileKey,
                                        versionName = rootModuleItem.entry.versionName,
                                        format = rootModuleItem.entry.format,
                                        sha256 = rootModuleItem.entry.sha256,
                                    ),
                                )
                            },
                            onCancelDownload = {
                                viewModel.dispatch(AuroraCatalogAction.CancelDownload(rootModuleItem.entry.id))
                            },
                            onFlashReady = { filePath ->
                                viewModel.dispatch(
                                    AuroraCatalogAction.InstallReadyFile(filePath, rootModuleItem.entry.format),
                                )
                            },
                            onSaveReady = { filePath, fileName ->
                                viewModel.dispatch(
                                    AuroraCatalogAction.SaveReadyFile(
                                        itemId = rootModuleItem.entry.id,
                                        filePath = filePath,
                                        fileName = fileName,
                                    ),
                                )
                            },
                        )
                    }
                }

                item { Spacer(modifier = Modifier.navigationBarsPadding().padding(bottom = 16.dp)) }
            }
        }
    }
}

@Composable
private fun MiuixStatusBadge(
    text: String,
    backgroundColor: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(backgroundColor)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MiuixModuleCatalogCard(
    item: AuroraModuleUiItem,
    onDownloadAndInstall: () -> Unit,
    onDownloadAndSave: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallReady: (String) -> Unit,
    onSaveReady: (String, String) -> Unit,
) {
    val entry = item.entry
    val (statusText, statusBg, statusFg) = when (item.status) {
        ModuleCompatibilityStatus.UP_TO_DATE -> Triple(
            stringResource(R.string.aurora_catalog_status_up_to_date),
            MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
            MiuixTheme.colorScheme.primary,
        )

        ModuleCompatibilityStatus.UPDATE_AVAILABLE -> Triple(
            stringResource(R.string.aurora_catalog_status_update_available),
            MiuixTheme.colorScheme.primary.copy(alpha = 0.16f),
            MiuixTheme.colorScheme.primary,
        )

        ModuleCompatibilityStatus.NOT_INSTALLED -> Triple(
            stringResource(R.string.aurora_catalog_status_not_installed),
            MiuixTheme.colorScheme.surfaceContainerHigh,
            MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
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
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MiuixTheme.textStyles.headline2,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = entry.packageName,
                        style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                MiuixStatusBadge(text = statusText, backgroundColor = statusBg, contentColor = statusFg)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiuixStatusBadge(
                    text = stringResource(R.string.aurora_catalog_xposed_api_badge, entry.xposedApi),
                    backgroundColor = MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                    contentColor = MiuixTheme.colorScheme.primary,
                )
                MiuixStatusBadge(
                    text = entry.format.uppercase(Locale.ROOT),
                    backgroundColor = MiuixTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                val sizeLabel = formatCatalogByteSize(entry.sizeBytes)
                if (sizeLabel.isNotEmpty()) {
                    MiuixStatusBadge(
                        text = sizeLabel,
                        backgroundColor = MiuixTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                MiuixSignatureStatusBadge(signatureStatus = item.signatureStatus)
            }

            if (item.signatureStatus == SignatureVerificationStatus.MISMATCH) {
                WarningCard(
                    isDark = InstallerTheme.isDark,
                    message = stringResource(R.string.aurora_catalog_signature_mismatch_desc),
                )
            }

            val installedText = if (item.installed.isInstalled) {
                stringResource(
                    R.string.aurora_catalog_version_pair,
                    item.installed.versionName.orEmpty().ifBlank { "?" },
                    item.installed.versionCode ?: 0L,
                )
            } else {
                stringResource(R.string.aurora_catalog_status_not_installed)
            }
            Text(
                text = "${stringResource(R.string.aurora_catalog_installed_version)}: $installedText\n" +
                    "${stringResource(R.string.aurora_catalog_available_version)}: " +
                    stringResource(R.string.aurora_catalog_version_pair, entry.versionName, entry.versionCode),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )

            if (entry.changelog.isNotBlank()) {
                Text(
                    text = entry.changelog,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }

            val primaryLabel = when {
                item.downloadState is AuroraDownloadState.Ready ->
                    stringResource(R.string.aurora_catalog_action_install_now)

                item.status == ModuleCompatibilityStatus.UPDATE_AVAILABLE ->
                    stringResource(R.string.aurora_catalog_action_update_version, entry.versionName)

                item.status == ModuleCompatibilityStatus.UP_TO_DATE ->
                    stringResource(R.string.aurora_catalog_action_reinstall_version, entry.versionName)

                else -> stringResource(R.string.aurora_catalog_action_download_install)
            }

            MiuixCatalogActionRow(
                downloadState = item.downloadState,
                primaryLabel = primaryLabel,
                onDownloadAndInstall = onDownloadAndInstall,
                onDownloadAndSave = onDownloadAndSave,
                onCancelDownload = onCancelDownload,
                onInstallReady = onInstallReady,
                onSaveReady = onSaveReady,
            )
        }
    }
}

@Composable
private fun MiuixTargetCatalogCard(
    item: AuroraTargetUiItem,
    onDownloadAndInstall: () -> Unit,
    onDownloadAndSave: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallReady: (String) -> Unit,
    onSaveReady: (String, String) -> Unit,
) {
    val entry = item.entry
    val isDark = InstallerTheme.isDark
    val (statusText, statusBg, statusFg) = when (item.status) {
        TargetCompatibilityStatus.NEEDS_DOWNGRADE -> Triple(
            stringResource(R.string.aurora_catalog_status_needs_downgrade),
            if (isDynamicColor) MiuixTheme.colorScheme.errorContainer else if (isDark) Color(0xFF381A1A) else Color(0xFFF8E2E2),
            if (isDynamicColor) MiuixTheme.colorScheme.onErrorContainer else Color(0xFFF72727),
        )

        TargetCompatibilityStatus.COMPATIBLE -> Triple(
            stringResource(R.string.aurora_catalog_status_compatible),
            MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
            MiuixTheme.colorScheme.primary,
        )

        TargetCompatibilityStatus.NEEDS_UPDATE -> Triple(
            stringResource(R.string.aurora_catalog_status_update_available),
            MiuixTheme.colorScheme.primary.copy(alpha = 0.16f),
            MiuixTheme.colorScheme.primary,
        )

        TargetCompatibilityStatus.NOT_INSTALLED -> Triple(
            stringResource(R.string.aurora_catalog_status_not_installed),
            MiuixTheme.colorScheme.surfaceContainerHigh,
            MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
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
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MiuixTheme.textStyles.headline2,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = entry.packageName,
                        style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                MiuixStatusBadge(text = statusText, backgroundColor = statusBg, contentColor = statusFg)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiuixStatusBadge(
                    text = entry.format.uppercase(Locale.ROOT),
                    backgroundColor = MiuixTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                val sizeLabel = formatCatalogByteSize(entry.sizeBytes)
                if (sizeLabel.isNotEmpty()) {
                    MiuixStatusBadge(
                        text = sizeLabel,
                        backgroundColor = MiuixTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                MiuixSignatureStatusBadge(signatureStatus = item.signatureStatus)
            }

            if (item.signatureStatus == SignatureVerificationStatus.MISMATCH) {
                WarningCard(
                    isDark = InstallerTheme.isDark,
                    message = stringResource(R.string.aurora_catalog_signature_mismatch_desc),
                )
            }

            val installedText = if (item.installed.isInstalled) {
                stringResource(
                    R.string.aurora_catalog_version_pair,
                    item.installed.versionName.orEmpty().ifBlank { "?" },
                    item.installed.versionCode ?: 0L,
                )
            } else {
                stringResource(R.string.aurora_catalog_status_not_installed)
            }
            Text(
                text = "${stringResource(R.string.aurora_catalog_installed_version)}: $installedText\n" +
                    "${stringResource(R.string.aurora_catalog_recommended_version)}: " +
                    stringResource(R.string.aurora_catalog_version_pair, entry.recommendedVersionName, entry.recommendedVersionCode),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )

            if (entry.note.isNotBlank()) {
                Text(
                    text = entry.note,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }

            val primaryLabel = when {
                item.downloadState is AuroraDownloadState.Ready &&
                    item.status == TargetCompatibilityStatus.NEEDS_DOWNGRADE ->
                    stringResource(R.string.aurora_catalog_action_install_downgrade)

                item.downloadState is AuroraDownloadState.Ready ->
                    stringResource(R.string.aurora_catalog_action_install_now)

                item.status == TargetCompatibilityStatus.NEEDS_DOWNGRADE ->
                    stringResource(R.string.aurora_catalog_action_downgrade_version, entry.recommendedVersionName)

                item.status == TargetCompatibilityStatus.COMPATIBLE ->
                    stringResource(R.string.aurora_catalog_action_reinstall_version, entry.recommendedVersionName)

                else -> stringResource(R.string.aurora_catalog_action_download_install)
            }

            MiuixCatalogActionRow(
                downloadState = item.downloadState,
                primaryLabel = primaryLabel,
                onDownloadAndInstall = onDownloadAndInstall,
                onDownloadAndSave = onDownloadAndSave,
                onCancelDownload = onCancelDownload,
                onInstallReady = onInstallReady,
                onSaveReady = onSaveReady,
            )
        }
    }
}

@Composable
private fun MiuixSignatureStatusBadge(signatureStatus: SignatureVerificationStatus) {
    val isDark = InstallerTheme.isDark
    when (signatureStatus) {
        SignatureVerificationStatus.VERIFIED -> MiuixStatusBadge(
            text = stringResource(R.string.aurora_catalog_signature_verified),
            backgroundColor = MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
            contentColor = MiuixTheme.colorScheme.primary,
        )

        SignatureVerificationStatus.MISMATCH -> MiuixStatusBadge(
            text = stringResource(R.string.aurora_catalog_signature_mismatch_badge),
            backgroundColor = if (isDynamicColor) {
                MiuixTheme.colorScheme.errorContainer
            } else if (isDark) {
                Color(0xFF381A1A)
            } else {
                Color(0xFFF8E2E2)
            },
            contentColor = if (isDynamicColor) MiuixTheme.colorScheme.onErrorContainer else Color(0xFFF72727),
        )

        SignatureVerificationStatus.UNVERIFIED -> Unit
    }
}

@Composable
private fun MiuixDeviceEnvironmentCard(
    env: DeviceEnvironmentSnapshot,
    canDirectFlashZip: Boolean,
    onOpenLabSettings: () -> Unit,
) {
    val rootLabel = when (env.rootMode) {
        RootMode.Magisk -> "Magisk"
        RootMode.KernelSU -> "KernelSU"
        RootMode.APatch -> "APatch"
        RootMode.None -> stringResource(R.string.aurora_catalog_env_root_none)
    }
    val abiText = env.primaryAbi.ifBlank { "-" }
    val androidText = if (env.androidSdk > 0) {
        "Android ${env.androidRelease.ifBlank { "?" }} (API ${env.androidSdk})"
    } else {
        "-"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.aurora_catalog_env_card_title),
                style = MiuixTheme.textStyles.headline2,
                fontWeight = FontWeight.SemiBold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MiuixStatusBadge(
                    text = "${stringResource(R.string.aurora_catalog_env_root_label)}: $rootLabel",
                    backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
                    contentColor = MiuixTheme.colorScheme.onSecondaryContainer,
                )
                MiuixStatusBadge(
                    text = "${stringResource(R.string.aurora_catalog_env_abi_label)}: $abiText",
                    backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
                    contentColor = MiuixTheme.colorScheme.onSecondaryContainer,
                )
                MiuixStatusBadge(
                    text = "${stringResource(R.string.aurora_catalog_env_android_label)}: $androidText",
                    backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
                    contentColor = MiuixTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = stringResource(
                    if (canDirectFlashZip) {
                        R.string.aurora_catalog_zip_flash_ready_hint
                    } else {
                        R.string.aurora_catalog_zip_save_only_hint
                    },
                ),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (!canDirectFlashZip && env.rootMode != RootMode.None) {
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(R.string.aurora_catalog_open_lab_settings),
                    onClick = onOpenLabSettings,
                )
            }
        }
    }
}

@Composable
private fun MiuixRootModuleCatalogCard(
    item: AuroraRootModuleUiItem,
    canDirectFlashZip: Boolean,
    onDownloadAndFlash: () -> Unit,
    onDownloadAndSave: () -> Unit,
    onCancelDownload: () -> Unit,
    onFlashReady: (String) -> Unit,
    onSaveReady: (String, String) -> Unit,
) {
    val entry = item.entry
    val isDark = InstallerTheme.isDark
    val errorBg = if (isDynamicColor) {
        MiuixTheme.colorScheme.errorContainer
    } else if (isDark) {
        Color(0xFF381A1A)
    } else {
        Color(0xFFF8E2E2)
    }
    val errorFg = if (isDynamicColor) MiuixTheme.colorScheme.onErrorContainer else Color(0xFFF72727)

    val (compatText, compatBg, compatFg) = when (item.compatibility) {
        RootModuleCompatibilityTier.RECOMMENDED -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_recommended),
            MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
            MiuixTheme.colorScheme.primary,
        )

        RootModuleCompatibilityTier.COMPATIBLE -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_compatible),
            MiuixTheme.colorScheme.secondaryContainer,
            MiuixTheme.colorScheme.onSecondaryContainer,
        )

        RootModuleCompatibilityTier.INCOMPATIBLE_ABI -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_incompatible_abi),
            errorBg,
            errorFg,
        )

        RootModuleCompatibilityTier.INCOMPATIBLE_ROOT -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_incompatible_root),
            errorBg,
            errorFg,
        )

        RootModuleCompatibilityTier.INCOMPATIBLE_SDK -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_incompatible_sdk),
            errorBg,
            errorFg,
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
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
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MiuixTheme.textStyles.headline2,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (entry.moduleId.isNotBlank()) {
                        Text(
                            text = entry.moduleId,
                            style = MiuixTheme.textStyles.footnote1,
                            fontFamily = FontFamily.Monospace,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                MiuixStatusBadge(
                    text = compatText,
                    backgroundColor = compatBg,
                    contentColor = compatFg,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MiuixStatusBadge(
                    text = entry.format.uppercase(Locale.ROOT),
                    backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
                    contentColor = MiuixTheme.colorScheme.onSecondaryContainer,
                )
                if (entry.category.isNotBlank()) {
                    MiuixStatusBadge(
                        text = entry.category.replaceFirstChar { it.titlecase(Locale.ROOT) },
                        backgroundColor = MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        contentColor = MiuixTheme.colorScheme.primary,
                    )
                }
                val sizeLabel = formatCatalogByteSize(entry.sizeBytes)
                if (sizeLabel.isNotEmpty()) {
                    MiuixStatusBadge(
                        text = sizeLabel,
                        backgroundColor = MiuixTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                when (item.installStatus) {
                    RootModuleInstallStatus.INSTALLED -> MiuixStatusBadge(
                        text = stringResource(R.string.aurora_catalog_status_installed),
                        backgroundColor = MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        contentColor = MiuixTheme.colorScheme.primary,
                    )

                    RootModuleInstallStatus.UPDATE_AVAILABLE -> MiuixStatusBadge(
                        text = stringResource(R.string.aurora_catalog_status_update_available),
                        backgroundColor = MiuixTheme.colorScheme.tertiaryContainer,
                        contentColor = MiuixTheme.colorScheme.onTertiaryContainer,
                    )

                    RootModuleInstallStatus.NOT_INSTALLED -> Unit
                }
            }

            val installedText = item.installedInfo?.let { info ->
                val ver = info.versionName.orEmpty().ifBlank { "?" }
                if (info.versionCode != null) {
                    stringResource(R.string.aurora_catalog_version_pair, ver, info.versionCode)
                } else {
                    ver
                }
            } ?: stringResource(R.string.aurora_catalog_status_not_installed)
            val catalogVerText = if (entry.versionCode > 0L) {
                stringResource(R.string.aurora_catalog_version_pair, entry.versionName, entry.versionCode)
            } else {
                entry.versionName
            }
            val universalLabel = stringResource(R.string.aurora_catalog_universal)
            val rootsSummary = entry.supportedRootModes.takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { it.replaceFirstChar { c -> c.titlecase(Locale.ROOT) } }
                ?: universalLabel
            val abisSummary = entry.supportedAbis.takeIf { it.isNotEmpty() }
                ?.joinToString(", ")
                ?: universalLabel
            Text(
                text = "${stringResource(R.string.aurora_catalog_installed_version)}: $installedText\n" +
                    "${stringResource(R.string.aurora_catalog_available_version)}: $catalogVerText\n" +
                    "${stringResource(R.string.aurora_catalog_root_mod_support_roots)}: $rootsSummary · " +
                    "${stringResource(R.string.aurora_catalog_root_mod_support_abis)}: $abisSummary",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )

            if (entry.note.isNotBlank()) {
                Text(
                    text = entry.note,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }

            val primaryLabel = when {
                canDirectFlashZip && item.downloadState is AuroraDownloadState.Ready ->
                    stringResource(R.string.aurora_catalog_action_flash_now)

                canDirectFlashZip ->
                    stringResource(R.string.aurora_catalog_action_download_flash)

                else -> stringResource(R.string.aurora_catalog_action_download_zip)
            }

            MiuixCatalogActionRow(
                downloadState = item.downloadState,
                primaryLabel = primaryLabel,
                allowDirectInstall = canDirectFlashZip,
                saveLabelResId = R.string.aurora_catalog_action_save_zip,
                onDownloadAndInstall = onDownloadAndFlash,
                onDownloadAndSave = onDownloadAndSave,
                onCancelDownload = onCancelDownload,
                onInstallReady = onFlashReady,
                onSaveReady = onSaveReady,
            )
        }
    }
}

@Composable
private fun MiuixCatalogActionRow(
    downloadState: AuroraDownloadState,
    primaryLabel: String,
    allowDirectInstall: Boolean = true,
    saveLabelResId: Int = R.string.aurora_catalog_action_save_apk,
    onDownloadAndInstall: () -> Unit,
    onDownloadAndSave: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallReady: (String) -> Unit,
    onSaveReady: (String, String) -> Unit,
) {
    when (downloadState) {
        is AuroraDownloadState.Downloading -> {
            val fraction = downloadState.progress.coerceIn(0f, 1f)
            val progressLabel = if (downloadState.totalBytes > 0L && downloadState.progress >= 0f) {
                val pct = (downloadState.progress * 100).toInt().coerceIn(0, 100)
                "${stringResource(R.string.aurora_catalog_downloading)} $pct% (${formatCatalogByteSize(downloadState.downloadedBytes)})"
            } else {
                "${stringResource(R.string.aurora_catalog_downloading)} ${formatCatalogByteSize(downloadState.downloadedBytes)}"
            }
            val contentColor = if (fraction < 0.45f) {
                if (isDynamicColor) MiuixTheme.colorScheme.onSecondaryContainerVariant else MiuixTheme.colorScheme.onSecondaryVariant
            } else {
                MiuixTheme.colorScheme.onPrimary
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProgressButton(
                    progress = fraction,
                    onClick = onCancelDownload,
                    modifier = Modifier.weight(1f),
                    colors = ProgressButtonDefaults.progressButtonColors(
                        trackColor = if (isDynamicColor) MiuixTheme.colorScheme.secondaryContainerVariant else MiuixTheme.colorScheme.secondaryVariant,
                        progressColor = MiuixTheme.colorScheme.primary,
                        contentColor = contentColor,
                    ),
                ) {
                    Text(
                        text = "$progressLabel · ${stringResource(R.string.cancel)}",
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        AuroraDownloadState.Verifying -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InfiniteProgressIndicator()
                Text(
                    text = stringResource(R.string.aurora_catalog_verifying_sha256),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
        }

        is AuroraDownloadState.Ready -> {
            if (allowDirectInstall) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        text = primaryLabel,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = { onInstallReady(downloadState.filePath) },
                    )
                    TextButton(
                        text = stringResource(
                            if (downloadState.savedToDownloads) {
                                R.string.aurora_catalog_action_saved
                            } else {
                                saveLabelResId
                            },
                        ),
                        enabled = !downloadState.savedToDownloads,
                        onClick = { onSaveReady(downloadState.filePath, downloadState.fileName) },
                    )
                }
            } else {
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(
                        if (downloadState.savedToDownloads) {
                            R.string.aurora_catalog_action_saved
                        } else {
                            saveLabelResId
                        },
                    ),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    enabled = !downloadState.savedToDownloads,
                    onClick = { onSaveReady(downloadState.filePath, downloadState.fileName) },
                )
            }
        }

        is AuroraDownloadState.Error -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = miuixCatalogErrorMessage(downloadState.errorType) +
                        (downloadState.detail?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""),
                    style = MiuixTheme.textStyles.footnote1,
                    color = if (isDynamicColor) MiuixTheme.colorScheme.error else Color(0xFFF72727),
                )
                if (allowDirectInstall) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            modifier = Modifier.weight(1f),
                            text = stringResource(R.string.retry),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            onClick = onDownloadAndInstall,
                        )
                        TextButton(
                            text = stringResource(saveLabelResId),
                            onClick = onDownloadAndSave,
                        )
                    }
                } else {
                    TextButton(
                        modifier = Modifier.fillMaxWidth(),
                        text = stringResource(R.string.retry),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = onDownloadAndSave,
                    )
                }
            }
        }

        AuroraDownloadState.Idle -> {
            if (allowDirectInstall) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        text = primaryLabel,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = onDownloadAndInstall,
                    )
                    TextButton(
                        text = stringResource(saveLabelResId),
                        onClick = onDownloadAndSave,
                    )
                }
            } else {
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    text = primaryLabel,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = onDownloadAndSave,
                )
            }
        }
    }
}

@Composable
private fun miuixCatalogErrorMessage(errorType: AuroraCatalogErrorType): String = when (errorType) {
    AuroraCatalogErrorType.INTERNET_DISABLED -> stringResource(R.string.aurora_catalog_internet_disabled_title)
    AuroraCatalogErrorType.NETWORK_ERROR -> stringResource(R.string.aurora_catalog_error_network)
    AuroraCatalogErrorType.INVALID_CATALOG -> stringResource(R.string.aurora_catalog_error_invalid_catalog)
    AuroraCatalogErrorType.INVALID_URL -> stringResource(R.string.aurora_catalog_error_invalid_url)
    AuroraCatalogErrorType.HTTP_ERROR -> stringResource(R.string.aurora_catalog_error_http)
    AuroraCatalogErrorType.CHECKSUM_MISMATCH -> stringResource(R.string.aurora_catalog_error_checksum)
    AuroraCatalogErrorType.STORAGE_ERROR -> stringResource(R.string.aurora_catalog_error_storage)
}
