// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.catalog

import com.rosan.installer.domain.settings.model.preferences.GithubUpdateChannel
import java.util.Locale
import kotlinx.serialization.Serializable

object AuroraCatalogConfig {
    const val DEFAULT_R2_BASE_URL: String = "https://dl.getauroramodule.my.id"
    const val DEFAULT_CATALOG_URL: String = "$DEFAULT_R2_BASE_URL/catalog.json"
    const val CACHE_SUBDIR: String = "catalog_downloads"
    const val DOWNLOADS_SUBDIR: String = "AuroraX"
    private const val PROXY_7ED: String = "https://gh.sevencdn.com/"
    private val GITHUB_PROXYABLE_HOSTS: Set<String> = setOf(
        "github.com",
        "raw.githubusercontent.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    internal fun proxyBaseUrl(channel: GithubUpdateChannel, customProxyUrl: String): String = when (channel) {
        GithubUpdateChannel.OFFICIAL -> ""
        GithubUpdateChannel.PROXY_7ED -> PROXY_7ED
        GithubUpdateChannel.CUSTOM -> customProxyUrl.trim()
    }

    internal fun isGithubProxyableUrl(url: String): Boolean {
        val normalized = url.trim().lowercase(Locale.ROOT)
        val withoutScheme = when {
            normalized.startsWith("https://") -> normalized.removePrefix("https://")
            normalized.startsWith("http://") -> normalized.removePrefix("http://")
            else -> return false
        }
        val host = withoutScheme.substringBefore('/').substringBefore(':')
        return host in GITHUB_PROXYABLE_HOSTS
    }
}

@Serializable
data class AuroraCatalog(
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val module: AuroraCatalogModule? = null,
    val targets: List<AuroraCatalogTarget> = emptyList(),
)

@Serializable
data class AuroraCatalogModule(
    val id: String,
    val name: String,
    val packageName: String,
    val xposedApi: Int = 102,
    val versionName: String,
    val versionCode: Long,
    val format: String = "apk",
    val sizeBytes: Long = 0L,
    val changelog: String = "",
    val downloadUrl: String,
    val sha256: String? = null,
    val signingCertSha256: String? = null,
)

@Serializable
data class AuroraCatalogTarget(
    val id: String,
    val name: String,
    val packageName: String,
    val maxSupportedVersionCode: Long,
    val minSupportedVersionCode: Long? = null,
    val recommendedVersionName: String,
    val recommendedVersionCode: Long,
    val format: String = "apk",
    val sizeBytes: Long = 0L,
    val downloadUrl: String,
    val sha256: String? = null,
    val signingCertSha256: String? = null,
    val note: String = "",
)

data class InstalledPackageStatus(
    val isInstalled: Boolean,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val signingCertSha256s: Set<String> = emptySet(),
)

enum class SignatureVerificationStatus {
    UNVERIFIED,
    VERIFIED,
    MISMATCH,
}

enum class ModuleCompatibilityStatus {
    NOT_INSTALLED,
    UPDATE_AVAILABLE,
    UP_TO_DATE,
}

enum class TargetCompatibilityStatus {
    NOT_INSTALLED,
    COMPATIBLE,
    NEEDS_DOWNGRADE,
    NEEDS_UPDATE,
}

enum class AuroraCatalogErrorType {
    INTERNET_DISABLED,
    NETWORK_ERROR,
    INVALID_CATALOG,
    INVALID_URL,
    HTTP_ERROR,
    CHECKSUM_MISMATCH,
    STORAGE_ERROR,
}

class AuroraCatalogException(
    val errorType: AuroraCatalogErrorType,
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message ?: errorType.name, cause)

sealed interface AuroraDownloadState {
    data object Idle : AuroraDownloadState

    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val progress: Float,
    ) : AuroraDownloadState

    data object Verifying : AuroraDownloadState

    data class Ready(
        val filePath: String,
        val fileName: String,
        val savedToDownloads: Boolean = false,
    ) : AuroraDownloadState

    data class Error(
        val errorType: AuroraCatalogErrorType,
        val detail: String? = null,
    ) : AuroraDownloadState
}

fun evaluateModuleStatus(
    module: AuroraCatalogModule,
    installed: InstalledPackageStatus,
): ModuleCompatibilityStatus {
    if (!installed.isInstalled || installed.versionCode == null) {
        return ModuleCompatibilityStatus.NOT_INSTALLED
    }
    return if (installed.versionCode < module.versionCode) {
        ModuleCompatibilityStatus.UPDATE_AVAILABLE
    } else {
        ModuleCompatibilityStatus.UP_TO_DATE
    }
}

fun evaluateTargetStatus(
    target: AuroraCatalogTarget,
    installed: InstalledPackageStatus,
): TargetCompatibilityStatus {
    if (!installed.isInstalled || installed.versionCode == null) {
        return TargetCompatibilityStatus.NOT_INSTALLED
    }
    return when {
        installed.versionCode > target.maxSupportedVersionCode -> TargetCompatibilityStatus.NEEDS_DOWNGRADE
        target.minSupportedVersionCode != null && installed.versionCode < target.minSupportedVersionCode ->
            TargetCompatibilityStatus.NEEDS_UPDATE
        else -> TargetCompatibilityStatus.COMPATIBLE
    }
}

fun normalizeSha256Fingerprint(raw: String?): String =
    raw.orEmpty()
        .replace(":", "")
        .replace("-", "")
        .replace(Regex("\\s+"), "")
        .lowercase(Locale.ROOT)

fun evaluateInstalledSignature(
    expectedCertSha256: String?,
    installed: InstalledPackageStatus,
): SignatureVerificationStatus {
    if (!installed.isInstalled) return SignatureVerificationStatus.UNVERIFIED
    val expectedSet = expectedCertSha256
        .orEmpty()
        .split(',', ';')
        .map { normalizeSha256Fingerprint(it) }
        .filter { it.isNotEmpty() }
        .toSet()
    if (expectedSet.isEmpty()) return SignatureVerificationStatus.UNVERIFIED
    if (installed.signingCertSha256s.isEmpty()) return SignatureVerificationStatus.MISMATCH

    val actualNormalized = installed.signingCertSha256s
        .map { normalizeSha256Fingerprint(it) }
        .filter { it.isNotEmpty() }
        .toSet()
    return if (actualNormalized.any { it in expectedSet }) {
        SignatureVerificationStatus.VERIFIED
    } else {
        SignatureVerificationStatus.MISMATCH
    }
}

fun resolveCatalogUrlWithProxy(
    rawUrl: String,
    channel: GithubUpdateChannel,
    customProxyUrl: String,
): String {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return ""
    if (!AuroraCatalogConfig.isGithubProxyableUrl(trimmed)) return trimmed

    val proxy = AuroraCatalogConfig.proxyBaseUrl(channel, customProxyUrl)
    if (proxy.isEmpty()) return trimmed

    return "${proxy.trimEnd('/')}/$trimmed"
}

fun buildDownloadFileName(
    packageName: String,
    versionName: String,
    format: String,
): String {
    val safePkg = packageName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "package" }
    val safeVer = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "latest" }
    val safeExt = format.trim().lowercase(Locale.ROOT)
        .removePrefix(".")
        .takeIf { it in setOf("apk", "apks", "xapk", "apkm", "zip") }
        ?: "apk"
    return "${safePkg}_v${safeVer}.$safeExt"
}
