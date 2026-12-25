// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.catalog

import com.rosan.installer.domain.settings.model.preferences.GithubUpdateChannel
import com.rosan.installer.ui.feature.settings.home.catalog.formatCatalogByteSize
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

class AuroraCatalogPolicyTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun evaluateModuleStatusDetectsNotInstalledUpdateAndUpToDate() {
        val module = AuroraCatalogModule(
            id = "aurora-mod",
            name = "Aurora Module",
            packageName = "com.aurora.maps",
            xposedApi = 102,
            versionName = "2.1.0",
            versionCode = 210L,
            downloadUrl = "https://github.com/Adz1207/AuroraX-Installer/releases/download/v2.1.0/mod.apk",
        )

        assertEquals(
            ModuleCompatibilityStatus.NOT_INSTALLED,
            evaluateModuleStatus(module, InstalledPackageStatus(isInstalled = false)),
        )
        assertEquals(
            ModuleCompatibilityStatus.UPDATE_AVAILABLE,
            evaluateModuleStatus(
                module,
                InstalledPackageStatus(isInstalled = true, versionName = "2.0.0", versionCode = 200L),
            ),
        )
        assertEquals(
            ModuleCompatibilityStatus.UP_TO_DATE,
            evaluateModuleStatus(
                module,
                InstalledPackageStatus(isInstalled = true, versionName = "2.1.0", versionCode = 210L),
            ),
        )
    }

    @Test
    fun evaluateTargetStatusDetectsDowngradeCompatibleAndUpdateNeeded() {
        val target = AuroraCatalogTarget(
            id = "target-1",
            name = "Target App",
            packageName = "com.example.target",
            maxSupportedVersionCode = 412000L,
            minSupportedVersionCode = 400000L,
            recommendedVersionName = "4.12.0",
            recommendedVersionCode = 412000L,
            format = "apks",
            downloadUrl = "https://github.com/Adz1207/AuroraX-Installer/releases/download/t1/target.apks",
        )

        assertEquals(
            TargetCompatibilityStatus.NOT_INSTALLED,
            evaluateTargetStatus(target, InstalledPackageStatus(isInstalled = false)),
        )
        assertEquals(
            TargetCompatibilityStatus.NEEDS_DOWNGRADE,
            evaluateTargetStatus(
                target,
                InstalledPackageStatus(isInstalled = true, versionName = "4.13.0", versionCode = 413000L),
            ),
        )
        assertEquals(
            TargetCompatibilityStatus.COMPATIBLE,
            evaluateTargetStatus(
                target,
                InstalledPackageStatus(isInstalled = true, versionName = "4.12.0", versionCode = 412000L),
            ),
        )
        assertEquals(
            TargetCompatibilityStatus.NEEDS_UPDATE,
            evaluateTargetStatus(
                target,
                InstalledPackageStatus(isInstalled = true, versionName = "3.9.0", versionCode = 390000L),
            ),
        )
    }

    @Test
    fun resolveCatalogUrlWithProxyAppliesOnlyToGithubHosts() {
        val githubUrl = "https://raw.githubusercontent.com/Adz1207/AuroraX-Installer/main/catalog.json"
        val mirrorUrl = "https://cdn.example.com/files/target.apks"

        assertEquals(
            githubUrl,
            resolveCatalogUrlWithProxy(githubUrl, GithubUpdateChannel.OFFICIAL, ""),
        )
        assertEquals(
            "https://gh.sevencdn.com/$githubUrl",
            resolveCatalogUrlWithProxy(githubUrl, GithubUpdateChannel.PROXY_7ED, ""),
        )
        assertEquals(
            "https://proxy.myhost.dev/$githubUrl",
            resolveCatalogUrlWithProxy(githubUrl, GithubUpdateChannel.CUSTOM, "https://proxy.myhost.dev/"),
        )
        assertEquals(
            mirrorUrl,
            resolveCatalogUrlWithProxy(mirrorUrl, GithubUpdateChannel.PROXY_7ED, ""),
        )
        assertEquals(
            AuroraCatalogConfig.DEFAULT_CATALOG_URL,
            resolveCatalogUrlWithProxy(
                AuroraCatalogConfig.DEFAULT_CATALOG_URL,
                GithubUpdateChannel.PROXY_7ED,
                "",
            ),
        )
        assertTrue(AuroraCatalogConfig.DEFAULT_CATALOG_URL.endsWith("/catalog.json"))
    }

    @Test
    fun buildDownloadFileNameSanitizesAndPreservesSupportedExtensions() {
        assertEquals(
            "com.aurora.maps_v2.4.0.apk",
            buildDownloadFileName("com.aurora.maps", "2.4.0", "apk"),
        )
        assertEquals(
            "com.example.target_v4.12.0_beta.apks",
            buildDownloadFileName("com.example.target", "4.12.0 beta", ".APKS"),
        )
        assertEquals(
            "com.example.target_v1.0.apk",
            buildDownloadFileName("com.example.target", "1.0", "exe"),
        )
    }

    @Test
    fun formatCatalogByteSizeFormatsReadableUnits() {
        assertEquals("", formatCatalogByteSize(0L))
        assertEquals("512 B", formatCatalogByteSize(512L))
        assertEquals("2 KB", formatCatalogByteSize(2048L))
        assertEquals("12.5 MB", formatCatalogByteSize((12.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun rootCatalogJsonParsesCleanlyWithXposedApi102ModuleAndTargets() {
        val candidatePaths = listOf(
            File("catalog.json"),
            File("../catalog.json"),
        )
        val catalogFile = candidatePaths.firstOrNull(File::isFile)
        assertNotNull(catalogFile, "Expected repository root catalog.json to exist")

        val parsed = json.decodeFromString<AuroraCatalog>(catalogFile.readText())
        assertEquals(1, parsed.schemaVersion)
        val module = assertNotNull(parsed.module)
        assertEquals(102, module.xposedApi)
        assertTrue(module.packageName.isNotBlank())
        assertTrue(parsed.targets.isNotEmpty())
        assertTrue(parsed.targets.all { it.maxSupportedVersionCode > 0L && it.downloadUrl.isNotBlank() })
    }

    @Test
    fun evaluateInstalledSignatureDetectsOriginalAndModifiedApks() {
        val officialCert = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val officialColonUpper = officialCert.chunked(2).joinToString(":").uppercase()
        val modCert = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"

        assertEquals(officialCert, normalizeSha256Fingerprint(officialColonUpper))

        assertEquals(
            SignatureVerificationStatus.UNVERIFIED,
            evaluateInstalledSignature(officialCert, InstalledPackageStatus(isInstalled = false)),
        )
        assertEquals(
            SignatureVerificationStatus.UNVERIFIED,
            evaluateInstalledSignature(
                "",
                InstalledPackageStatus(isInstalled = true, versionCode = 1L, signingCertSha256s = setOf(officialCert)),
            ),
        )
        assertEquals(
            SignatureVerificationStatus.VERIFIED,
            evaluateInstalledSignature(
                officialColonUpper,
                InstalledPackageStatus(isInstalled = true, versionCode = 1L, signingCertSha256s = setOf(officialCert)),
            ),
        )
        assertEquals(
            SignatureVerificationStatus.VERIFIED,
            evaluateInstalledSignature(
                "000000,$officialColonUpper",
                InstalledPackageStatus(isInstalled = true, versionCode = 1L, signingCertSha256s = setOf(officialCert)),
            ),
        )
        assertEquals(
            SignatureVerificationStatus.MISMATCH,
            evaluateInstalledSignature(
                officialCert,
                InstalledPackageStatus(isInstalled = true, versionCode = 1L, signingCertSha256s = setOf(modCert)),
            ),
        )
        assertEquals(
            SignatureVerificationStatus.MISMATCH,
            evaluateInstalledSignature(
                officialCert,
                InstalledPackageStatus(isInstalled = true, versionCode = 1L, signingCertSha256s = emptySet()),
            ),
        )
    }
}
