// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.ota

import com.rosan.installer.domain.aurora.license.AuroraLicenseConfig
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

object AuroraOtaConfig {
    const val DEFAULT_OTA_URL: String = "${AuroraLicenseConfig.DEFAULT_LICENSE_API_BASE_URL}/v1/app/version"
    const val CACHE_SUBDIR: String = "catalog_downloads"
    const val OTA_APK_FILENAME: String = "aurorax-ota-update.apk"
}

@Serializable
data class AuroraOtaRemoteInfo(
    val minVersionCode: Long = 0L,
    val latestVersionCode: Long = 0L,
    val latestVersionName: String = "",
    val downloadUrl: String = "",
    val sha256: String = "",
    val changelog: String = "",
    val updatedAt: Long = 0L,
)

sealed interface AuroraOtaStatus {
    data object UpToDate : AuroraOtaStatus

    data class OptionalUpdate(val info: AuroraOtaRemoteInfo) : AuroraOtaStatus

    data class ForceUpdate(val info: AuroraOtaRemoteInfo) : AuroraOtaStatus
}

enum class AuroraOtaErrorType {
    INTERNET_DISABLED,
    DOWNLOAD_FAILED,
    SHA256_MISMATCH,
    INSTALL_LAUNCH_FAILED,
}

sealed interface AuroraOtaDownloadState {
    data object Idle : AuroraOtaDownloadState

    data class Downloading(
        val bytesRead: Long,
        val totalBytes: Long,
        val progress: Float?,
    ) : AuroraOtaDownloadState

    data object Verifying : AuroraOtaDownloadState

    data class ReadyToInstall(val filePath: String) : AuroraOtaDownloadState

    data class Error(val reason: AuroraOtaErrorType) : AuroraOtaDownloadState
}

fun evaluateOtaPolicy(
    currentVersionCode: Long,
    remote: AuroraOtaRemoteInfo,
): AuroraOtaStatus {
    val cleanUrl = remote.downloadUrl.trim()
    if (cleanUrl.isEmpty() || !cleanUrl.startsWith("https://", ignoreCase = true)) {
        return AuroraOtaStatus.UpToDate
    }
    if (remote.minVersionCode > 0L && currentVersionCode < remote.minVersionCode) {
        return AuroraOtaStatus.ForceUpdate(remote)
    }
    if (remote.latestVersionCode > currentVersionCode) {
        return AuroraOtaStatus.OptionalUpdate(remote)
    }
    return AuroraOtaStatus.UpToDate
}

interface AuroraOtaRepository {
    val otaStatus: StateFlow<AuroraOtaStatus>
    val downloadState: StateFlow<AuroraOtaDownloadState>

    suspend fun checkOtaUpdate(force: Boolean = false): AuroraOtaStatus

    suspend fun downloadOtaApk(info: AuroraOtaRemoteInfo): AuroraOtaDownloadState

    fun launchOtaInstall(filePath: String): Boolean

    fun resetDownloadState()
}
