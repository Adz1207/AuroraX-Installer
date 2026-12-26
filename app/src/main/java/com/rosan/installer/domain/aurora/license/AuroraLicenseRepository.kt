// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.license

interface AuroraLicenseRepository {
    fun getDeviceId(): String

    fun getDeviceName(): String

    suspend fun getCachedLicense(nowMs: Long = System.currentTimeMillis()): AuroraLicenseResult?

    suspend fun hasStoredToken(): Boolean

    suspend fun activate(licenseKey: String): AuroraLicenseResult

    suspend fun verifyOnline(): AuroraLicenseResult

    suspend fun deactivate(): Result<Unit>

    suspend fun clearLocalLicense()
}
