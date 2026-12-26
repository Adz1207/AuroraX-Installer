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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosan.installer.R
import com.rosan.installer.domain.aurora.AuroraAccessConfig
import com.rosan.installer.domain.aurora.AuroraAccessSnapshot
import com.rosan.installer.domain.aurora.AuroraAccessState
import com.rosan.installer.domain.aurora.AuroraAccessVerifier
import com.rosan.installer.domain.aurora.license.AuroraLicenseErrorType
import com.rosan.installer.domain.aurora.ota.AuroraOtaDownloadState
import com.rosan.installer.domain.aurora.ota.AuroraOtaRepository
import com.rosan.installer.domain.aurora.ota.AuroraOtaStatus
import com.rosan.installer.ui.core.icons.AppIcons
import java.util.Locale
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
fun AuroraAccessGate(
    verifier: AuroraAccessVerifier,
    otaRepository: AuroraOtaRepository = koinInject(),
    onClose: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val state by verifier.accessState.collectAsStateWithLifecycle()
    val otaStatus by otaRepository.otaStatus.collectAsStateWithLifecycle()
    val otaDownloadState by otaRepository.downloadState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var isActivatingLicense by remember { mutableStateOf(false) }
    var optionalUpdateDismissed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(verifier) {
        val _ = verifier.verify(force = false)
    }

    LaunchedEffect(otaRepository) {
        val _ = otaRepository.checkOtaUpdate(force = false)
    }

    val forceUpdate = otaStatus as? AuroraOtaStatus.ForceUpdate
    if (forceUpdate != null) {
        AuroraForceUpdateScreen(
            info = forceUpdate.info,
            downloadState = otaDownloadState,
            onStartUpdate = {
                scope.launch {
                    val result = otaRepository.downloadOtaApk(forceUpdate.info)
                    if (result is AuroraOtaDownloadState.ReadyToInstall) {
                        val _ = otaRepository.launchOtaInstall(result.filePath)
                    }
                }
            },
            onInstallDownloaded = { path ->
                val _ = otaRepository.launchOtaInstall(path)
            },
            onRetryCheck = {
                scope.launch {
                    otaRepository.resetDownloadState()
                    val _ = otaRepository.checkOtaUpdate(force = true)
                }
            },
        )
        return
    }

    when (val current = state) {
        is AuroraAccessState.Authorized -> {
            content()
            val optionalUpdate = otaStatus as? AuroraOtaStatus.OptionalUpdate
            if (optionalUpdate != null && !optionalUpdateDismissed) {
                AuroraOptionalUpdateDialog(
                    info = optionalUpdate.info,
                    downloadState = otaDownloadState,
                    onStartUpdate = {
                        scope.launch {
                            val result = otaRepository.downloadOtaApk(optionalUpdate.info)
                            if (result is AuroraOtaDownloadState.ReadyToInstall) {
                                val _ = otaRepository.launchOtaInstall(result.filePath)
                            }
                        }
                    },
                    onInstallDownloaded = { path ->
                        val _ = otaRepository.launchOtaInstall(path)
                    },
                    onDismiss = {
                        optionalUpdateDismissed = true
                        otaRepository.resetDownloadState()
                    },
                )
            }
        }

        is AuroraAccessState.Checking -> AuroraAccessCheckingScreen()

        is AuroraAccessState.Denied -> AuroraAccessDeniedScreen(
            snapshot = current.snapshot,
            isActivatingLicense = isActivatingLicense,
            onActivateLicense = { rawKey ->
                if (!isActivatingLicense) {
                    scope.launch {
                        isActivatingLicense = true
                        try {
                            val _ = verifier.activateLicense(rawKey)
                        } finally {
                            isActivatingLicense = false
                        }
                    }
                }
            },
            onRetry = {
                scope.launch {
                    val _ = otaRepository.checkOtaUpdate(force = true)
                    val _ = verifier.verify(force = true)
                }
            },
            onClose = onClose,
        )
    }
}

@Composable
private fun AuroraAccessCheckingScreen() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(40.dp),
                color = Color(0xFF2563EB),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.aurora_gate_checking),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
fun AuroraAccessDeniedScreen(
    snapshot: AuroraAccessSnapshot,
    isActivatingLicense: Boolean = false,
    onActivateLicense: (String) -> Unit = {},
    onRetry: () -> Unit,
    onClose: (() -> Unit)? = null,
) {
    val uriHandler = LocalUriHandler.current
    var licenseInput by rememberSaveable { mutableStateOf("") }
    val auroraGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF1D4ED8), Color(0xFF0EA5E9)),
    )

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
                    .background(auroraGradient),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppIcons.DisableAdbVerify,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(38.dp),
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = stringResource(R.string.aurora_gate_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.aurora_gate_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Primary Access Activation Card (Active Aurora Members via /klaim + Non-Member Subscriptions)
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
                        text = stringResource(R.string.aurora_license_gate_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.aurora_license_gate_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (snapshot.hasLocalAuroraEnvironment && snapshot.licenseError == null) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.aurora_license_member_claim_hint),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }

                    snapshot.licenseError?.let { errorType ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = licenseErrorMessage(errorType, snapshot.licenseErrorDetail),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }

                    OutlinedTextField(
                        value = licenseInput,
                        onValueChange = { licenseInput = it.uppercase(Locale.ROOT) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !isActivatingLicense,
                        label = { Text(stringResource(R.string.aurora_license_key_label)) },
                        placeholder = { Text("AURORA-XXXX-XXXX-XXXX") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                        shape = RoundedCornerShape(12.dp),
                    )

                    Button(
                        onClick = { onActivateLicense(licenseInput) },
                        enabled = !isActivatingLicense && licenseInput.trim().length >= 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (isActivatingLicense) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(stringResource(R.string.aurora_license_activating))
                        } else {
                            Text(
                                text = stringResource(R.string.aurora_license_activate_btn),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = { uriHandler.openUri(AuroraAccessConfig.AURORA_CLAIM_BOT_URL) },
                        enabled = !isActivatingLicense,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_telegram),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.aurora_license_claim_bot_btn),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Button(
                onClick = { uriHandler.openUri(AuroraAccessConfig.AURORA_TELEGRAM_URL) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1D4ED8),
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_telegram),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.aurora_gate_join_telegram),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Retry,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.aurora_gate_retry),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            if (onClose != null) {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(onClick = onClose) {
                    Text(text = stringResource(R.string.cancel))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.aurora_gate_footer_note),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun licenseErrorMessage(
    errorType: AuroraLicenseErrorType,
    detail: String?,
): String = when (errorType) {
    AuroraLicenseErrorType.INVALID_KEY -> stringResource(R.string.aurora_license_err_invalid_key)
    AuroraLicenseErrorType.REVOKED -> stringResource(R.string.aurora_license_err_revoked)
    AuroraLicenseErrorType.EXPIRED -> stringResource(R.string.aurora_license_err_expired)
    AuroraLicenseErrorType.DEVICE_TRANSFERRED -> {
        if (!detail.isNullOrBlank()) {
            stringResource(R.string.aurora_license_err_transferred_named, detail)
        } else {
            stringResource(R.string.aurora_license_err_transferred)
        }
    }

    AuroraLicenseErrorType.GRACE_EXPIRED -> stringResource(R.string.aurora_license_err_grace_expired)
    AuroraLicenseErrorType.INVALID_SIGNATURE -> stringResource(R.string.aurora_license_err_invalid_sig)
    AuroraLicenseErrorType.INTERNET_DISABLED -> stringResource(R.string.aurora_license_err_internet_disabled)
    AuroraLicenseErrorType.NETWORK_ERROR -> stringResource(R.string.aurora_license_err_network)
    AuroraLicenseErrorType.SERVER_ERROR -> stringResource(R.string.aurora_license_err_server)
}
