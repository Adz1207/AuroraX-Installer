// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.ui.feature.settings.home.catalog

import com.rosan.installer.domain.aurora.catalog.AuroraCatalogErrorType
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogModule
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogRootModule
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogTarget
import com.rosan.installer.domain.aurora.catalog.AuroraDownloadState
import com.rosan.installer.domain.aurora.catalog.DeviceEnvironmentSnapshot
import com.rosan.installer.domain.aurora.catalog.InstalledPackageStatus
import com.rosan.installer.domain.aurora.catalog.InstalledRootModuleStatus
import com.rosan.installer.domain.aurora.catalog.ModuleCompatibilityStatus
import com.rosan.installer.domain.aurora.catalog.RootModuleCompatibilityTier
import com.rosan.installer.domain.aurora.catalog.RootModuleInstallStatus
import com.rosan.installer.domain.aurora.catalog.SignatureVerificationStatus
import com.rosan.installer.domain.aurora.catalog.TargetCompatibilityStatus
import com.rosan.installer.domain.settings.model.config.Authorizer
import com.rosan.installer.domain.settings.model.preferences.RootMode
import java.util.Locale

data class AuroraModuleUiItem(
    val entry: AuroraCatalogModule,
    val installed: InstalledPackageStatus,
    val status: ModuleCompatibilityStatus,
    val signatureStatus: SignatureVerificationStatus = SignatureVerificationStatus.UNVERIFIED,
    val downloadState: AuroraDownloadState = AuroraDownloadState.Idle,
)

data class AuroraTargetUiItem(
    val entry: AuroraCatalogTarget,
    val installed: InstalledPackageStatus,
    val status: TargetCompatibilityStatus,
    val signatureStatus: SignatureVerificationStatus = SignatureVerificationStatus.UNVERIFIED,
    val downloadState: AuroraDownloadState = AuroraDownloadState.Idle,
)

data class AuroraRootModuleUiItem(
    val entry: AuroraCatalogRootModule,
    val compatibility: RootModuleCompatibilityTier,
    val installStatus: RootModuleInstallStatus = RootModuleInstallStatus.NOT_INSTALLED,
    val installedInfo: InstalledRootModuleStatus? = null,
    val downloadState: AuroraDownloadState = AuroraDownloadState.Idle,
)

data class AuroraCatalogUiState(
    val isLoading: Boolean = false,
    val isInternetAllowed: Boolean = false,
    val activeAuthorizer: Authorizer = Authorizer.Global,
    val isModuleFlashEnabled: Boolean = false,
    val deviceEnvironment: DeviceEnvironmentSnapshot = DeviceEnvironmentSnapshot(),
    val updatedAt: String = "",
    val moduleItem: AuroraModuleUiItem? = null,
    val targetItems: List<AuroraTargetUiItem> = emptyList(),
    val rootModuleItems: List<AuroraRootModuleUiItem> = emptyList(),
    val error: AuroraCatalogErrorType? = null,
    val errorDetail: String? = null,
) {
    val needsDowngradeCount: Int
        get() = targetItems.count { it.status == TargetCompatibilityStatus.NEEDS_DOWNGRADE }

    val signatureMismatchCount: Int
        get() = (if (moduleItem?.signatureStatus == SignatureVerificationStatus.MISMATCH) 1 else 0) +
            targetItems.count { it.signatureStatus == SignatureVerificationStatus.MISMATCH }

    val canDirectFlashZip: Boolean
        get() = isModuleFlashEnabled && deviceEnvironment.rootMode != RootMode.None

    val hasLoadedContent: Boolean
        get() = moduleItem != null || targetItems.isNotEmpty() || rootModuleItems.isNotEmpty()
}

sealed interface AuroraCatalogAction {
    data class LoadCatalog(val force: Boolean = false) : AuroraCatalogAction

    data object RefreshInstalledStatuses : AuroraCatalogAction

    data class DownloadAndInstall(
        val itemId: String,
        val downloadUrl: String,
        val packageName: String,
        val versionName: String,
        val format: String,
        val sha256: String?,
    ) : AuroraCatalogAction

    data class DownloadAndSave(
        val itemId: String,
        val downloadUrl: String,
        val packageName: String,
        val versionName: String,
        val format: String,
        val sha256: String?,
    ) : AuroraCatalogAction

    data class CancelDownload(val itemId: String) : AuroraCatalogAction

    data class InstallReadyFile(
        val filePath: String,
        val format: String,
    ) : AuroraCatalogAction

    data class SaveReadyFile(
        val itemId: String,
        val filePath: String,
        val fileName: String,
    ) : AuroraCatalogAction
}

sealed interface AuroraCatalogEvent {
    data class LaunchInstaller(
        val filePath: String,
        val format: String,
    ) : AuroraCatalogEvent

    data class ShowMessage(
        val messageResId: Int,
        val arg: String? = null,
    ) : AuroraCatalogEvent
}

fun formatCatalogByteSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
