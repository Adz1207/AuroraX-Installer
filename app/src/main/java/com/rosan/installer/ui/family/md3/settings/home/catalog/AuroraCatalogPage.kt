// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
@file:OptIn(ExperimentalMaterial3Api::class)

package com.rosan.installer.ui.family.md3.settings.home.catalog

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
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
import com.rosan.installer.ui.family.md3.widget.setting.AppExpressiveBackButton
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraCatalogAction
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraCatalogEvent
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraCatalogInstallLauncher
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraCatalogViewModel
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraModuleUiItem
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraRootModuleUiItem
import com.rosan.installer.ui.feature.settings.home.catalog.AuroraTargetUiItem
import com.rosan.installer.ui.feature.settings.home.catalog.formatCatalogByteSize
import com.rosan.installer.ui.md3.theme.getMaterial3AppBarColor
import com.rosan.installer.ui.md3.theme.installerMaterial3BlurEffect
import com.rosan.installer.ui.md3.theme.rememberMaterial3BlurBackdrop
import com.rosan.installer.ui.navigation.LocalNavigator
import com.rosan.installer.ui.navigation.Route
import com.rosan.installer.ui.util.OnLifecycleEvent
import java.util.Locale
import org.koin.androidx.compose.koinViewModel
import top.yukonga.miuix.kmp.blur.layerBackdrop

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AuroraCatalogPage(
    useBlur: Boolean,
    viewModel: AuroraCatalogViewModel = koinViewModel(),
) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topAppBarState)
    val backdrop = rememberMaterial3BlurBackdrop(useBlur)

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
        modifier = Modifier
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            LargeFlexibleTopAppBar(
                modifier = Modifier.installerMaterial3BlurEffect(backdrop),
                windowInsets = TopAppBarDefaults.windowInsets.add(WindowInsets(left = 12.dp)),
                title = {
                    Text(stringResource(R.string.aurora_catalog_title))
                },
                navigationIcon = {
                    Row {
                        AppExpressiveBackButton { navigator.pop() }
                        Spacer(modifier = Modifier.size(16.dp))
                    }
                },
                actions = {
                    IconButton(
                        enabled = uiState.isInternetAllowed && !uiState.isLoading,
                        onClick = { viewModel.dispatch(AuroraCatalogAction.LoadCatalog(force = true)) },
                    ) {
                        Icon(
                            imageVector = AppIcons.Retry,
                            contentDescription = stringResource(R.string.aurora_catalog_refresh),
                        )
                    }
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
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = paddingValues.calculateTopPadding() + 8.dp,
                bottom = paddingValues.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!uiState.isInternetAllowed) {
                item {
                    InternetDisabledCard(
                        onOpenNetworkSettings = { navigator.push(Route.Network) },
                    )
                }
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
                            CircularProgressIndicator()
                            Text(
                                text = stringResource(R.string.aurora_catalog_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                return@LazyColumn
            }

            uiState.error?.let { errorType ->
                item {
                    CatalogErrorCard(
                        errorType = errorType,
                        detail = uiState.errorDetail,
                        onRetry = { viewModel.dispatch(AuroraCatalogAction.LoadCatalog(force = true)) },
                    )
                }
            }

            if (uiState.hasLoadedContent && uiState.signatureMismatchCount > 0) {
                item {
                    ElevatedCard(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.aurora_catalog_signature_alert_title,
                                    uiState.signatureMismatchCount,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                text = stringResource(R.string.aurora_catalog_signature_mismatch_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            if (uiState.hasLoadedContent) {
                item {
                    DowngradeNoticeCard(
                        needsDowngradeCount = uiState.needsDowngradeCount,
                        isRootAuthorizer = uiState.activeAuthorizer == Authorizer.Root,
                    )
                }
            }

            uiState.moduleItem?.let { moduleItem ->
                item {
                    SectionLabel(title = stringResource(R.string.aurora_catalog_section_module))
                }
                item(key = "module_${moduleItem.entry.id}") {
                    ModuleCatalogCard(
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
                    Spacer(modifier = Modifier.height(4.dp))
                    SectionLabel(title = stringResource(R.string.aurora_catalog_section_targets))
                }
                items(
                    items = uiState.targetItems,
                    key = { "target_${it.entry.id}" },
                ) { targetItem ->
                    TargetCatalogCard(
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
                    Spacer(modifier = Modifier.height(4.dp))
                    SectionLabel(title = stringResource(R.string.aurora_catalog_section_root_modules))
                }
                item(key = "device_environment_summary") {
                    DeviceEnvironmentCard(
                        env = uiState.deviceEnvironment,
                        canDirectFlashZip = uiState.canDirectFlashZip,
                        onOpenLabSettings = { navigator.push(Route.Lab) },
                    )
                }
                items(
                    items = uiState.rootModuleItems,
                    key = { "root_module_${it.entry.id}" },
                ) { rootModuleItem ->
                    val fileKey = rootModuleItem.entry.moduleId.ifBlank { rootModuleItem.entry.id }
                    RootModuleCatalogCard(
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
        }
    }
}

@Composable
private fun SectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
private fun StatusPill(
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun InternetDisabledCard(onOpenNetworkSettings: () -> Unit) {
    ElevatedCard(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.aurora_catalog_internet_disabled_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = stringResource(R.string.aurora_catalog_internet_disabled_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onOpenNetworkSettings,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(stringResource(R.string.aurora_catalog_open_network_settings))
            }
        }
    }
}

@Composable
private fun CatalogErrorCard(
    errorType: AuroraCatalogErrorType,
    detail: String?,
    onRetry: () -> Unit,
) {
    ElevatedCard(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = catalogErrorMessage(errorType),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                )
            }
            FilledTonalButton(
                onClick = onRetry,
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(
                    imageVector = AppIcons.Retry,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.retry))
            }
        }
    }
}

@Composable
private fun DowngradeNoticeCard(
    needsDowngradeCount: Int,
    isRootAuthorizer: Boolean,
) {
    val containerColor = if (needsDowngradeCount > 0) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (needsDowngradeCount > 0) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    ElevatedCard(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Info,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (needsDowngradeCount > 0) {
                        stringResource(R.string.aurora_catalog_downgrade_alert_title, needsDowngradeCount)
                    } else {
                        stringResource(R.string.aurora_catalog_downgrade_tip_title)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                )
            }
            Text(
                text = stringResource(R.string.aurora_catalog_downgrade_tip_desc),
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.9f),
            )
            if (!isRootAuthorizer) {
                Text(
                    text = stringResource(R.string.aurora_catalog_root_downgrade_note),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = contentColor,
                )
            }
        }
    }
}

@Composable
private fun ModuleCatalogCard(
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
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )

        ModuleCompatibilityStatus.UPDATE_AVAILABLE -> Triple(
            stringResource(R.string.aurora_catalog_status_update_available),
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )

        ModuleCompatibilityStatus.NOT_INSTALLED -> Triple(
            stringResource(R.string.aurora_catalog_status_not_installed),
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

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
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = entry.packageName,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(text = statusText, containerColor = statusBg, contentColor = statusFg)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    text = stringResource(R.string.aurora_catalog_xposed_api_badge, entry.xposedApi),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                StatusPill(
                    text = entry.format.uppercase(Locale.ROOT),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val sizeLabel = formatCatalogByteSize(entry.sizeBytes)
                if (sizeLabel.isNotEmpty()) {
                    StatusPill(
                        text = sizeLabel,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SignatureStatusPill(signatureStatus = item.signatureStatus)
            }

            if (item.signatureStatus == SignatureVerificationStatus.MISMATCH) {
                SignatureMismatchInlineNotice()
            }

            VersionSummaryBlock(
                installedText = if (item.installed.isInstalled) {
                    stringResource(
                        R.string.aurora_catalog_version_pair,
                        item.installed.versionName.orEmpty().ifBlank { "?" },
                        item.installed.versionCode ?: 0L,
                    )
                } else {
                    stringResource(R.string.aurora_catalog_status_not_installed)
                },
                catalogLabel = stringResource(R.string.aurora_catalog_available_version),
                catalogText = stringResource(
                    R.string.aurora_catalog_version_pair,
                    entry.versionName,
                    entry.versionCode,
                ),
            )

            if (entry.changelog.isNotBlank()) {
                Text(
                    text = entry.changelog,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val isSignatureMismatch = item.signatureStatus == SignatureVerificationStatus.MISMATCH
            val primaryLabel = when {
                item.downloadState is AuroraDownloadState.Ready ->
                    stringResource(R.string.aurora_catalog_action_install_now)

                item.status == ModuleCompatibilityStatus.UPDATE_AVAILABLE ->
                    stringResource(R.string.aurora_catalog_action_update_version, entry.versionName)

                item.status == ModuleCompatibilityStatus.UP_TO_DATE ->
                    stringResource(R.string.aurora_catalog_action_reinstall_version, entry.versionName)

                else -> stringResource(R.string.aurora_catalog_action_download_install)
            }

            CatalogDownloadActionArea(
                downloadState = item.downloadState,
                primaryLabel = primaryLabel,
                isHighlightPrimary = isSignatureMismatch || item.status != ModuleCompatibilityStatus.UP_TO_DATE,
                isErrorHighlight = isSignatureMismatch,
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
private fun TargetCatalogCard(
    item: AuroraTargetUiItem,
    onDownloadAndInstall: () -> Unit,
    onDownloadAndSave: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallReady: (String) -> Unit,
    onSaveReady: (String, String) -> Unit,
) {
    val entry = item.entry
    val (statusText, statusBg, statusFg) = when (item.status) {
        TargetCompatibilityStatus.NEEDS_DOWNGRADE -> Triple(
            stringResource(R.string.aurora_catalog_status_needs_downgrade),
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )

        TargetCompatibilityStatus.COMPATIBLE -> Triple(
            stringResource(R.string.aurora_catalog_status_compatible),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )

        TargetCompatibilityStatus.NEEDS_UPDATE -> Triple(
            stringResource(R.string.aurora_catalog_status_update_available),
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )

        TargetCompatibilityStatus.NOT_INSTALLED -> Triple(
            stringResource(R.string.aurora_catalog_status_not_installed),
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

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
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = entry.packageName,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(text = statusText, containerColor = statusBg, contentColor = statusFg)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    text = entry.format.uppercase(Locale.ROOT),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val sizeLabel = formatCatalogByteSize(entry.sizeBytes)
                if (sizeLabel.isNotEmpty()) {
                    StatusPill(
                        text = sizeLabel,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SignatureStatusPill(signatureStatus = item.signatureStatus)
            }

            if (item.signatureStatus == SignatureVerificationStatus.MISMATCH) {
                SignatureMismatchInlineNotice()
            }

            VersionSummaryBlock(
                installedText = if (item.installed.isInstalled) {
                    stringResource(
                        R.string.aurora_catalog_version_pair,
                        item.installed.versionName.orEmpty().ifBlank { "?" },
                        item.installed.versionCode ?: 0L,
                    )
                } else {
                    stringResource(R.string.aurora_catalog_status_not_installed)
                },
                catalogLabel = stringResource(R.string.aurora_catalog_recommended_version),
                catalogText = stringResource(
                    R.string.aurora_catalog_version_pair,
                    entry.recommendedVersionName,
                    entry.recommendedVersionCode,
                ),
            )

            if (entry.note.isNotBlank()) {
                Text(
                    text = entry.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val isSignatureMismatch = item.signatureStatus == SignatureVerificationStatus.MISMATCH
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

            CatalogDownloadActionArea(
                downloadState = item.downloadState,
                primaryLabel = primaryLabel,
                isHighlightPrimary = isSignatureMismatch || item.status == TargetCompatibilityStatus.NEEDS_DOWNGRADE,
                isErrorHighlight = isSignatureMismatch || item.status == TargetCompatibilityStatus.NEEDS_DOWNGRADE,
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
private fun SignatureStatusPill(signatureStatus: SignatureVerificationStatus) {
    when (signatureStatus) {
        SignatureVerificationStatus.VERIFIED -> StatusPill(
            text = stringResource(R.string.aurora_catalog_signature_verified),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )

        SignatureVerificationStatus.MISMATCH -> StatusPill(
            text = stringResource(R.string.aurora_catalog_signature_mismatch_badge),
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        )

        SignatureVerificationStatus.UNVERIFIED -> Unit
    }
}

@Composable
private fun SignatureMismatchInlineNotice() {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(R.string.aurora_catalog_signature_mismatch_desc),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun VersionSummaryBlock(
    installedText: String,
    catalogLabel: String,
    catalogText: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "${stringResource(R.string.aurora_catalog_installed_version)}: $installedText",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "$catalogLabel: $catalogText",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun DeviceEnvironmentCard(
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

    ElevatedCard(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
        ),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.aurora_catalog_env_card_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusPill(
                    text = "${stringResource(R.string.aurora_catalog_env_root_label)}: $rootLabel",
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                )
                StatusPill(
                    text = "${stringResource(R.string.aurora_catalog_env_abi_label)}: $abiText",
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                )
                StatusPill(
                    text = "${stringResource(R.string.aurora_catalog_env_android_label)}: $androidText",
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            if (!canDirectFlashZip && env.rootMode != RootMode.None) {
                OutlinedButton(
                    onClick = onOpenLabSettings,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(stringResource(R.string.aurora_catalog_open_lab_settings))
                }
            }
        }
    }
}

@Composable
private fun RootModuleCatalogCard(
    item: AuroraRootModuleUiItem,
    canDirectFlashZip: Boolean,
    onDownloadAndFlash: () -> Unit,
    onDownloadAndSave: () -> Unit,
    onCancelDownload: () -> Unit,
    onFlashReady: (String) -> Unit,
    onSaveReady: (String, String) -> Unit,
) {
    val entry = item.entry
    val (compatText, compatBg, compatFg) = when (item.compatibility) {
        RootModuleCompatibilityTier.RECOMMENDED -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_recommended),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )

        RootModuleCompatibilityTier.COMPATIBLE -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_compatible),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )

        RootModuleCompatibilityTier.INCOMPATIBLE_ABI -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_incompatible_abi),
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )

        RootModuleCompatibilityTier.INCOMPATIBLE_ROOT -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_incompatible_root),
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )

        RootModuleCompatibilityTier.INCOMPATIBLE_SDK -> Triple(
            stringResource(R.string.aurora_catalog_root_mod_incompatible_sdk),
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
    }

    val isIncompatible = item.compatibility != RootModuleCompatibilityTier.RECOMMENDED &&
        item.compatibility != RootModuleCompatibilityTier.COMPATIBLE

    ElevatedCard(
        colors = CardDefaults.cardColors(
            containerColor = if (isIncompatible) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceBright
            },
        ),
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
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (entry.moduleId.isNotBlank()) {
                        Text(
                            text = entry.moduleId,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    text = compatText,
                    containerColor = compatBg,
                    contentColor = compatFg,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusPill(
                    text = entry.format.uppercase(Locale.ROOT),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                if (entry.category.isNotBlank()) {
                    StatusPill(
                        text = entry.category.replaceFirstChar { it.titlecase(Locale.ROOT) },
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                val sizeLabel = formatCatalogByteSize(entry.sizeBytes)
                if (sizeLabel.isNotEmpty()) {
                    StatusPill(
                        text = sizeLabel,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when (item.installStatus) {
                    RootModuleInstallStatus.INSTALLED -> StatusPill(
                        text = stringResource(R.string.aurora_catalog_status_installed),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )

                    RootModuleInstallStatus.UPDATE_AVAILABLE -> StatusPill(
                        text = stringResource(R.string.aurora_catalog_status_update_available),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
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
            VersionSummaryBlock(
                installedText = installedText,
                catalogLabel = stringResource(R.string.aurora_catalog_available_version),
                catalogText = catalogVerText,
            )

            val universalLabel = stringResource(R.string.aurora_catalog_universal)
            val rootsSummary = entry.supportedRootModes.takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { it.replaceFirstChar { c -> c.titlecase(Locale.ROOT) } }
                ?: universalLabel
            val abisSummary = entry.supportedAbis.takeIf { it.isNotEmpty() }
                ?.joinToString(", ")
                ?: universalLabel
            Text(
                text = "${stringResource(R.string.aurora_catalog_root_mod_support_roots)}: $rootsSummary · " +
                    "${stringResource(R.string.aurora_catalog_root_mod_support_abis)}: $abisSummary",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (entry.note.isNotBlank()) {
                Text(
                    text = entry.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val primaryLabel = when {
                canDirectFlashZip && item.downloadState is AuroraDownloadState.Ready ->
                    stringResource(R.string.aurora_catalog_action_flash_now)

                canDirectFlashZip ->
                    stringResource(R.string.aurora_catalog_action_download_flash)

                else -> stringResource(R.string.aurora_catalog_action_download_zip)
            }

            CatalogDownloadActionArea(
                downloadState = item.downloadState,
                primaryLabel = primaryLabel,
                isHighlightPrimary = item.compatibility == RootModuleCompatibilityTier.RECOMMENDED,
                isErrorHighlight = false,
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
private fun CatalogDownloadActionArea(
    downloadState: AuroraDownloadState,
    primaryLabel: String,
    isHighlightPrimary: Boolean,
    isErrorHighlight: Boolean = false,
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val progressText = if (downloadState.totalBytes > 0L && downloadState.progress >= 0f) {
                    val percent = (downloadState.progress * 100).toInt().coerceIn(0, 100)
                    "${formatCatalogByteSize(downloadState.downloadedBytes)} / ${formatCatalogByteSize(downloadState.totalBytes)} ($percent%)"
                } else {
                    formatCatalogByteSize(downloadState.downloadedBytes).ifEmpty {
                        stringResource(R.string.aurora_catalog_downloading)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.aurora_catalog_downloading),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (downloadState.progress >= 0f) {
                    LinearProgressIndicator(
                        progress = { downloadState.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                OutlinedButton(
                    onClick = onCancelDownload,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Icon(
                        imageVector = AppIcons.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.cancel))
                }
            }
        }

        AuroraDownloadState.Verifying -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.aurora_catalog_verifying_sha256),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        is AuroraDownloadState.Ready -> {
            if (allowDirectInstall) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onInstallReady(downloadState.filePath) },
                        modifier = Modifier.weight(1f),
                        colors = if (isErrorHighlight) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                    ) {
                        Text(text = primaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { onSaveReady(downloadState.filePath, downloadState.fileName) },
                        enabled = !downloadState.savedToDownloads,
                    ) {
                        Icon(
                            imageVector = if (downloadState.savedToDownloads) AppIcons.Check else AppIcons.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (downloadState.savedToDownloads) {
                                    R.string.aurora_catalog_action_saved
                                } else {
                                    saveLabelResId
                                },
                            ),
                        )
                    }
                }
            } else {
                Button(
                    onClick = { onSaveReady(downloadState.filePath, downloadState.fileName) },
                    enabled = !downloadState.savedToDownloads,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = if (downloadState.savedToDownloads) AppIcons.Check else AppIcons.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (downloadState.savedToDownloads) {
                                R.string.aurora_catalog_action_saved
                            } else {
                                saveLabelResId
                            },
                        ),
                    )
                }
            }
        }

        is AuroraDownloadState.Error -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = catalogErrorMessage(downloadState.errorType) +
                        (downloadState.detail?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                if (allowDirectInstall) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onDownloadAndInstall,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = stringResource(R.string.retry), maxLines = 1)
                        }
                        OutlinedButton(onClick = onDownloadAndSave) {
                            Icon(
                                imageVector = AppIcons.Save,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(saveLabelResId))
                        }
                    }
                } else {
                    Button(
                        onClick = onDownloadAndSave,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.retry), maxLines = 1)
                    }
                }
            }
        }

        AuroraDownloadState.Idle -> {
            if (allowDirectInstall) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isHighlightPrimary) {
                        Button(
                            onClick = onDownloadAndInstall,
                            modifier = Modifier.weight(1f),
                            colors = if (isErrorHighlight) {
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                        ) {
                            Icon(
                                imageVector = AppIcons.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = primaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onDownloadAndInstall,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = AppIcons.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = primaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    OutlinedButton(onClick = onDownloadAndSave) {
                        Icon(
                            imageVector = AppIcons.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(saveLabelResId))
                    }
                }
            } else {
                if (isHighlightPrimary) {
                    Button(
                        onClick = onDownloadAndSave,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = AppIcons.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = primaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onDownloadAndSave,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = AppIcons.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = primaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun catalogErrorMessage(errorType: AuroraCatalogErrorType): String = when (errorType) {
    AuroraCatalogErrorType.INTERNET_DISABLED -> stringResource(R.string.aurora_catalog_internet_disabled_title)
    AuroraCatalogErrorType.NETWORK_ERROR -> stringResource(R.string.aurora_catalog_error_network)
    AuroraCatalogErrorType.INVALID_CATALOG -> stringResource(R.string.aurora_catalog_error_invalid_catalog)
    AuroraCatalogErrorType.INVALID_URL -> stringResource(R.string.aurora_catalog_error_invalid_url)
    AuroraCatalogErrorType.HTTP_ERROR -> stringResource(R.string.aurora_catalog_error_http)
    AuroraCatalogErrorType.CHECKSUM_MISMATCH -> stringResource(R.string.aurora_catalog_error_checksum)
    AuroraCatalogErrorType.STORAGE_ERROR -> stringResource(R.string.aurora_catalog_error_storage)
}
