// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.framework.aurora

import com.rosan.installer.domain.aurora.AuroraAccessConfig
import com.rosan.installer.domain.aurora.AuroraAccessSnapshot
import com.rosan.installer.domain.aurora.AuroraAccessState
import com.rosan.installer.domain.aurora.evaluateAuroraAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AuroraAccessVerifierTest {
    @Test
    fun authorizedWhenZygiskLsposedAndAuroraMapsActive() {
        val snapshot = AuroraAccessSnapshot(
            activeRootModules = listOf("zygisk_lsposed"),
            isAuroraPackageInstalled = true,
            isAuroraPackageEnabled = true,
            rootAccessGranted = true,
        )
        assertTrue(snapshot.isAuthorized)
        assertIs<AuroraAccessState.Authorized>(evaluateAuroraAccess(snapshot))
    }

    @Test
    fun authorizedWhenVectorAndAuroraMapsActive() {
        val snapshot = AuroraAccessSnapshot(
            activeRootModules = listOf("zygisk_vector"),
            isAuroraPackageInstalled = true,
            isAuroraPackageEnabled = true,
            rootAccessGranted = true,
        )
        assertTrue(snapshot.isAuthorized)
        assertIs<AuroraAccessState.Authorized>(evaluateAuroraAccess(snapshot))
    }

    @Test
    fun deniedWhenRootModuleActiveButAuroraMapsMissing() {
        val snapshot = AuroraAccessSnapshot(
            activeRootModules = listOf("zygisk_lsposed"),
            isAuroraPackageInstalled = false,
            isAuroraPackageEnabled = false,
            rootAccessGranted = true,
        )
        assertFalse(snapshot.isAuthorized)
        assertIs<AuroraAccessState.Denied>(evaluateAuroraAccess(snapshot))
    }

    @Test
    fun deniedWhenRootModuleActiveButAuroraMapsDisabled() {
        val snapshot = AuroraAccessSnapshot(
            activeRootModules = listOf("zygisk_vector"),
            isAuroraPackageInstalled = true,
            isAuroraPackageEnabled = false,
            rootAccessGranted = true,
        )
        assertFalse(snapshot.isAuthorized)
        assertIs<AuroraAccessState.Denied>(evaluateAuroraAccess(snapshot))
    }

    @Test
    fun deniedWhenAuroraMapsActiveButNoRequiredRootModule() {
        val snapshot = AuroraAccessSnapshot(
            activeRootModules = emptyList(),
            isAuroraPackageInstalled = true,
            isAuroraPackageEnabled = true,
            rootAccessGranted = true,
        )
        assertFalse(snapshot.isAuthorized)
        assertIs<AuroraAccessState.Denied>(evaluateAuroraAccess(snapshot))
    }

    @Test
    fun parseRootProbeOutputHandlesActiveModulesAndEnabledPackage() {
        val raw = """
            AURORA_ROOT_OK
            AURORA_MOD:zygisk_lsposed
            AURORA_MOD:unknown_other_mod
            AURORA_PKG:ENABLED
        """.trimIndent()
        val parsed = AuroraAccessVerifierImpl.parseRootProbeOutput(raw)
        assertTrue(parsed.rootGranted)
        assertEquals(listOf("zygisk_lsposed"), parsed.activeModules)
        assertTrue(parsed.pkgInstalled)
        assertTrue(parsed.pkgEnabled)
    }

    @Test
    fun parseRootProbeOutputHandlesVectorAndDisabledPackage() {
        val raw = """
            AURORA_ROOT_OK
            AURORA_MOD:zygisk_vector
            AURORA_PKG:DISABLED
        """.trimIndent()
        val parsed = AuroraAccessVerifierImpl.parseRootProbeOutput(raw)
        assertTrue(parsed.rootGranted)
        assertEquals(listOf("zygisk_vector"), parsed.activeModules)
        assertTrue(parsed.pkgInstalled)
        assertFalse(parsed.pkgEnabled)
    }

    @Test
    fun parseRootProbeOutputHandlesPermissionDenied() {
        val parsed = AuroraAccessVerifierImpl.parseRootProbeOutput("Permission denied")
        assertFalse(parsed.rootGranted)
        assertTrue(parsed.activeModules.isEmpty())
        assertFalse(parsed.pkgInstalled)
        assertFalse(parsed.pkgEnabled)
    }

    @Test
    fun configConstantsMatchAuroraRequirements() {
        assertEquals(listOf("zygisk_lsposed", "zygisk_vector"), AuroraAccessConfig.REQUIRED_ROOT_MODULES)
        assertEquals("com.aurora.maps", AuroraAccessConfig.REQUIRED_AURORA_PACKAGE)
        assertEquals("https://t.me/Auroramodule", AuroraAccessConfig.AURORA_TELEGRAM_URL)
    }
}
