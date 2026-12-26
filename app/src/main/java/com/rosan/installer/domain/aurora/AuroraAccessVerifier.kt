// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora

import com.rosan.installer.domain.aurora.license.AuroraLicenseErrorType
import com.rosan.installer.domain.aurora.license.AuroraLicenseInfo
import com.rosan.installer.domain.aurora.license.AuroraLicenseResult
import kotlinx.coroutines.flow.StateFlow

object AuroraAccessConfig {
    val REQUIRED_ROOT_MODULES: List<String> = listOf("zygisk_lsposed", "zygisk_vector")
    const val REQUIRED_AURORA_PACKAGE: String = "com.aurora.maps"
    const val AURORA_TELEGRAM_URL: String = "https://t.me/Auroramodule"
    const val AURORA_TELEGRAM_HANDLE: String = "@Auroramodule"
    const val AURORA_CLAIM_BOT_URL: String = "https://t.me/auroraX_bukan_bot?start=klaim"
    const val AURORA_CLAIM_BOT_HANDLE: String = "@auroraX_bukan_bot"
    const val UPSTREAM_SOURCE_URL: String = "https://github.com/wxxsfxyzm/InstallerX-Revived"
}

enum class AuroraAccessGrantType {
    AURORA_MEMBER,
    LICENSE_KEY,
}

data class AuroraAccessSnapshot(
    val activeRootModules: List<String>,
    val isAuroraPackageInstalled: Boolean,
    val isAuroraPackageEnabled: Boolean,
    val rootAccessGranted: Boolean,
    val licenseInfo: AuroraLicenseInfo? = null,
    val licenseError: AuroraLicenseErrorType? = null,
    val licenseErrorDetail: String? = null,
) {
    val hasActiveRootModule: Boolean
        get() = activeRootModules.isNotEmpty()

    val hasActiveAuroraPackage: Boolean
        get() = isAuroraPackageInstalled && isAuroraPackageEnabled

    val hasLocalAuroraEnvironment: Boolean
        get() = hasActiveRootModule && hasActiveAuroraPackage

    val isAuroraMember: Boolean
        get() = licenseInfo?.isMemberTier == true

    val hasActiveLicense: Boolean
        get() = licenseInfo != null

    val grantType: AuroraAccessGrantType?
        get() = when {
            licenseInfo == null -> null
            licenseInfo.isMemberTier -> AuroraAccessGrantType.AURORA_MEMBER
            else -> AuroraAccessGrantType.LICENSE_KEY
        }

    val isAuthorized: Boolean
        get() = hasActiveLicense
}

sealed interface AuroraAccessState {
    data object Checking : AuroraAccessState

    data class Authorized(val snapshot: AuroraAccessSnapshot) : AuroraAccessState

    data class Denied(val snapshot: AuroraAccessSnapshot) : AuroraAccessState
}

fun evaluateAuroraAccess(snapshot: AuroraAccessSnapshot): AuroraAccessState = if (snapshot.isAuthorized) {
    AuroraAccessState.Authorized(snapshot)
} else {
    AuroraAccessState.Denied(snapshot)
}

interface AuroraAccessVerifier {
    val accessState: StateFlow<AuroraAccessState>

    suspend fun verify(force: Boolean = false): AuroraAccessState

    suspend fun activateLicense(licenseKey: String): AuroraLicenseResult

    suspend fun deactivateLicense(): Result<Unit>

    suspend fun refreshLicenseOnline(): AuroraLicenseResult
}
