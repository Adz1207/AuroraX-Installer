// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.catalog

import com.rosan.installer.domain.settings.model.preferences.GithubUpdateChannel
import com.rosan.installer.domain.settings.model.preferences.RootMode
import java.util.Locale
import kotlinx.serialization.Serializable

object AuroraCatalogConfig {
    const val DEFAULT_R2_BASE_URL: String = "https://dl.getauroramodule.my.id"
    const val DEFAULT_CATALOG_URL: String = "$DEFAULT_R2_BASE_URL/catalog-v2.json"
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
    val rootModules: List<AuroraCatalogRootModule> = emptyList(),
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

@Serializable
data class AuroraCatalogRootModule(
    val id: String,
    val moduleId: String = "",
    val name: String,
    val category: String = "zygisk",
    val versionName: String,
    val versionCode: Long = 0L,
    val format: String = "zip",
    val sizeBytes: Long = 0L,
    val downloadUrl: String,
    val sha256: String? = null,
    val supportedRootModes: List<String> = emptyList(),
    val recommendedRootModes: List<String> = emptyList(),
    val supportedAbis: List<String> = emptyList(),
    val minAndroidSdk: Int? = null,
    val maxAndroidSdk: Int? = null,
    val note: String = "",
)

data class InstalledRootModuleStatus(
    val id: String,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val enabled: Boolean = true,
)

data class DeviceEnvironmentSnapshot(
    val rootMode: RootMode = RootMode.None,
    val primaryAbi: String = "",
    val supportedAbis: List<String> = emptyList(),
    val androidSdk: Int = 0,
    val androidRelease: String = "",
    val installedModules: Map<String, InstalledRootModuleStatus> = emptyMap(),
)

enum class RootModuleCompatibilityTier {
    RECOMMENDED,
    COMPATIBLE,
    INCOMPATIBLE_ROOT,
    INCOMPATIBLE_SDK,
    INCOMPATIBLE_ABI,
}

enum class RootModuleInstallStatus {
    NOT_INSTALLED,
    UPDATE_AVAILABLE,
    INSTALLED,
}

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

fun normalizeRootModeToken(raw: String?): String = when (
    raw.orEmpty().trim().lowercase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "")
) {
    "magisk" -> "magisk"
    "kernelsu", "ksu", "ksunext", "kernelsunext", "sukisu", "sukisuultra" -> "kernelsu"
    "apatch", "apd" -> "apatch"
    else -> raw.orEmpty().trim().lowercase(Locale.ROOT)
}

fun rootModeToToken(rootMode: RootMode): String = when (rootMode) {
    RootMode.Magisk -> "magisk"
    RootMode.KernelSU -> "kernelsu"
    RootMode.APatch -> "apatch"
    RootMode.None -> ""
}

fun normalizeAbiToken(raw: String?): String =
    raw.orEmpty().trim().lowercase(Locale.ROOT)

fun evaluateRootModuleCompatibility(
    module: AuroraCatalogRootModule,
    env: DeviceEnvironmentSnapshot,
): RootModuleCompatibilityTier {
    val allowedAbis = module.supportedAbis
        .map { normalizeAbiToken(it) }
        .filter { it.isNotEmpty() && it != "all" && it != "universal" }
        .toSet()
    val deviceAbis = buildSet {
        normalizeAbiToken(env.primaryAbi).takeIf { it.isNotEmpty() }?.let { val _ = add(it) }
        env.supportedAbis.map { normalizeAbiToken(it) }.filter { it.isNotEmpty() }.forEach { val _ = add(it) }
    }
    if (allowedAbis.isNotEmpty() && deviceAbis.isNotEmpty() && deviceAbis.none { it in allowedAbis }) {
        return RootModuleCompatibilityTier.INCOMPATIBLE_ABI
    }

    if (env.androidSdk > 0) {
        if (module.minAndroidSdk != null && env.androidSdk < module.minAndroidSdk) {
            return RootModuleCompatibilityTier.INCOMPATIBLE_SDK
        }
        if (module.maxAndroidSdk != null && env.androidSdk > module.maxAndroidSdk) {
            return RootModuleCompatibilityTier.INCOMPATIBLE_SDK
        }
    }

    val deviceRootToken = rootModeToToken(env.rootMode)
    val supportedRoots = module.supportedRootModes
        .map { normalizeRootModeToken(it) }
        .filter { it.isNotEmpty() && it != "all" && it != "any" }
        .toSet()
    if (deviceRootToken.isNotEmpty() && supportedRoots.isNotEmpty() && deviceRootToken !in supportedRoots) {
        return RootModuleCompatibilityTier.INCOMPATIBLE_ROOT
    }

    val recommendedRoots = module.recommendedRootModes
        .map { normalizeRootModeToken(it) }
        .filter { it.isNotEmpty() }
        .toSet()
    return if (deviceRootToken.isNotEmpty() && deviceRootToken in recommendedRoots) {
        RootModuleCompatibilityTier.RECOMMENDED
    } else {
        RootModuleCompatibilityTier.COMPATIBLE
    }
}

fun evaluateRootModuleInstallStatus(
    module: AuroraCatalogRootModule,
    env: DeviceEnvironmentSnapshot,
): Pair<RootModuleInstallStatus, InstalledRootModuleStatus?> {
    val targetId = module.moduleId.trim().lowercase(Locale.ROOT)
    if (targetId.isEmpty()) return RootModuleInstallStatus.NOT_INSTALLED to null
    val installed = env.installedModules.entries
        .firstOrNull { (key, _) -> key.trim().lowercase(Locale.ROOT) == targetId }
        ?.value
        ?: return RootModuleInstallStatus.NOT_INSTALLED to null

    val status = if (module.versionCode > 0L && installed.versionCode != null && installed.versionCode < module.versionCode) {
        RootModuleInstallStatus.UPDATE_AVAILABLE
    } else {
        RootModuleInstallStatus.INSTALLED
    }
    return status to installed
}

fun rootModuleSortPriority(tier: RootModuleCompatibilityTier): Int = when (tier) {
    RootModuleCompatibilityTier.RECOMMENDED -> 0
    RootModuleCompatibilityTier.COMPATIBLE -> 1
    RootModuleCompatibilityTier.INCOMPATIBLE_ROOT -> 2
    RootModuleCompatibilityTier.INCOMPATIBLE_SDK -> 3
    RootModuleCompatibilityTier.INCOMPATIBLE_ABI -> 4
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
