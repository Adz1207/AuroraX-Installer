// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora

import kotlinx.coroutines.flow.StateFlow

object AuroraAccessConfig {
    val REQUIRED_ROOT_MODULES: List<String> = listOf("zygisk_lsposed", "zygisk_vector")
    const val REQUIRED_AURORA_PACKAGE: String = "com.aurora.maps"
    const val AURORA_TELEGRAM_URL: String = "https://t.me/Auroramodule"
    const val AURORA_TELEGRAM_HANDLE: String = "@Auroramodule"
    const val UPSTREAM_SOURCE_URL: String = "https://github.com/wxxsfxyzm/InstallerX-Revived"
}

data class AuroraAccessSnapshot(
    val activeRootModules: List<String>,
    val isAuroraPackageInstalled: Boolean,
    val isAuroraPackageEnabled: Boolean,
    val rootAccessGranted: Boolean,
) {
    val hasActiveRootModule: Boolean
        get() = activeRootModules.isNotEmpty()

    val hasActiveAuroraPackage: Boolean
        get() = isAuroraPackageInstalled && isAuroraPackageEnabled

    val isAuthorized: Boolean
        get() = hasActiveRootModule && hasActiveAuroraPackage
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
}
