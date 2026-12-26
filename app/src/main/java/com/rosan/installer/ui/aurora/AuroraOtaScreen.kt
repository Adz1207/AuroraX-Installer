// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.ui.aurora

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rosan.installer.BuildConfig
import com.rosan.installer.R
import com.rosan.installer.domain.aurora.ota.AuroraOtaDownloadState
import com.rosan.installer.domain.aurora.ota.AuroraOtaErrorType
import com.rosan.installer.domain.aurora.ota.AuroraOtaRemoteInfo
import com.rosan.installer.ui.core.icons.AppIcons
import com.rosan.installer.ui.feature.settings.home.catalog.formatCatalogByteSize

@Composable
fun AuroraForceUpdateScreen(
    info: AuroraOtaRemoteInfo,
    downloadState: AuroraOtaDownloadState,
    onStartUpdate: () -> Unit,
    onInstallDownloaded: (String) -> Unit,
    onRetryCheck: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val gradient = Brush.linearGradient(
        colors = listOf(Color(0xFF1D4ED8), Color(0xFF0EA5E9)),
    )
    val targetVersionLabel = info.latestVersionName.ifBlank {
        "v${info.latestVersionCode.coerceAtLeast(info.minVersionCode)}"
    }
    val isBusy = downloadState is AuroraOtaDownloadState.Downloading ||
        downloadState is AuroraOtaDownloadState.Verifying

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(gradient),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppIcons.Update,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(38.dp),
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = stringResource(R.string.aurora_ota_force_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.aurora_ota_force_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(20.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.aurora_ota_version_compare,
                            "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            "$targetVersionLabel (${info.latestVersionCode.coerceAtLeast(info.minVersionCode)})",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    if (info.changelog.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.aurora_ota_changelog_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = info.changelog,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    OtaDownloadProgressSection(downloadState = downloadState)

                    val readyPath = (downloadState as? AuroraOtaDownloadState.ReadyToInstall)?.filePath
                    Button(
                        onClick = {
                            if (readyPath != null) {
                                onInstallDownloaded(readyPath)
                            } else {
                                onStartUpdate()
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1D4ED8),
                            contentColor = Color.White,
                        ),
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = if (downloadState is AuroraOtaDownloadState.Verifying) {
                                    stringResource(R.string.aurora_ota_verifying)
                                } else {
                                    stringResource(R.string.aurora_ota_downloading)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        } else {
                            Icon(
                                imageVector = AppIcons.Download,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (readyPath != null) {
                                    stringResource(R.string.aurora_ota_install_now_btn)
                                } else {
                                    stringResource(R.string.aurora_ota_update_now_btn)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { uriHandler.openUri(info.downloadUrl) },
                        enabled = info.downloadUrl.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.aurora_ota_open_browser_btn),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            TextButton(
                onClick = onRetryCheck,
                enabled = !isBusy,
            ) {
                Icon(
                    imageVector = AppIcons.Retry,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.aurora_gate_retry))
            }
        }
    }
}

@Composable
fun AuroraOptionalUpdateDialog(
    info: AuroraOtaRemoteInfo,
    downloadState: AuroraOtaDownloadState,
    onStartUpdate: () -> Unit,
    onInstallDownloaded: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val targetVersionLabel = info.latestVersionName.ifBlank { "v${info.latestVersionCode}" }
    val isBusy = downloadState is AuroraOtaDownloadState.Downloading ||
        downloadState is AuroraOtaDownloadState.Verifying
    val readyPath = (downloadState as? AuroraOtaDownloadState.ReadyToInstall)?.filePath

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = {
            Text(
                text = stringResource(R.string.aurora_ota_optional_title, targetVersionLabel),
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.aurora_ota_optional_desc),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (info.changelog.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = info.changelog,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                OtaDownloadProgressSection(downloadState = downloadState)
                if (downloadState is AuroraOtaDownloadState.Error && info.downloadUrl.isNotBlank()) {
                    TextButton(
                        onClick = { uriHandler.openUri(info.downloadUrl) },
                    ) {
                        Text(stringResource(R.string.aurora_ota_open_browser_btn))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (readyPath != null) {
                        onInstallDownloaded(readyPath)
                    } else {
                        onStartUpdate()
                    }
                },
                enabled = !isBusy,
            ) {
                Text(
                    text = when {
                        isBusy -> stringResource(R.string.aurora_ota_downloading)
                        readyPath != null -> stringResource(R.string.aurora_ota_install_now_btn)
                        else -> stringResource(R.string.aurora_ota_update_now_btn)
                    },
                )
            }
        },
        dismissButton = {
            if (!isBusy) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.aurora_ota_later_btn))
                }
            }
        },
    )
}

@Composable
private fun OtaDownloadProgressSection(
    downloadState: AuroraOtaDownloadState,
) {
    when (downloadState) {
        is AuroraOtaDownloadState.Idle -> Unit

        is AuroraOtaDownloadState.Downloading -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val progress = downloadState.progress
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val pct = (progress * 100f).toInt().coerceIn(0, 100)
                    val sizeDetail = if (downloadState.totalBytes > 0L) {
                        "${formatCatalogByteSize(downloadState.bytesRead)} / ${formatCatalogByteSize(downloadState.totalBytes)}"
                    } else {
                        formatCatalogByteSize(downloadState.bytesRead)
                    }
                    Text(
                        text = "$pct% · $sizeDetail",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = formatCatalogByteSize(downloadState.bytesRead).ifBlank {
                            stringResource(R.string.aurora_ota_downloading)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        is AuroraOtaDownloadState.Verifying -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = stringResource(R.string.aurora_ota_verifying),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        is AuroraOtaDownloadState.ReadyToInstall -> {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.aurora_ota_ready_hint),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }

        is AuroraOtaDownloadState.Error -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = otaErrorMessage(downloadState.reason),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun otaErrorMessage(reason: AuroraOtaErrorType): String = when (reason) {
    AuroraOtaErrorType.INTERNET_DISABLED -> stringResource(R.string.aurora_ota_err_internet_disabled)
    AuroraOtaErrorType.DOWNLOAD_FAILED -> stringResource(R.string.aurora_ota_err_download_failed)
    AuroraOtaErrorType.SHA256_MISMATCH -> stringResource(R.string.aurora_ota_err_sha256_mismatch)
    AuroraOtaErrorType.INSTALL_LAUNCH_FAILED -> stringResource(R.string.aurora_ota_err_install_failed)
}
