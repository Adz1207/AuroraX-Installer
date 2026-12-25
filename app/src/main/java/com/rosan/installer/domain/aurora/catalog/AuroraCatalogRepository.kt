// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.catalog

import kotlinx.coroutines.flow.Flow

interface AuroraCatalogRepository {
    suspend fun fetchCatalog(force: Boolean = false): Result<AuroraCatalog>

    fun queryInstalledStatus(packageName: String): InstalledPackageStatus

    fun downloadPackage(
        downloadUrl: String,
        fileName: String,
        expectedSha256: String? = null,
    ): Flow<AuroraDownloadState>

    suspend fun saveToPublicDownloads(
        cacheFilePath: String,
        fileName: String,
    ): Result<String>

    fun getCachedFilePath(
        fileName: String,
        expectedSha256: String? = null,
    ): String?
}
