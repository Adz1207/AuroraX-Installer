// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.ota

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AuroraOtaPolicyTest {
    @Test
    fun evaluateOtaPolicyTriggersForceUpdateBelowMinVersionCode() {
        val remote = AuroraOtaRemoteInfo(
            minVersionCode = 70L,
            latestVersionCode = 72L,
            latestVersionName = "2.5.0",
            downloadUrl = "https://dl.getauroramodule.my.id/app/aurorax-latest.apk",
        )

        val status = evaluateOtaPolicy(currentVersionCode = 65L, remote = remote)
        val force = assertIs<AuroraOtaStatus.ForceUpdate>(status)
        assertEquals(70L, force.info.minVersionCode)
    }

    @Test
    fun evaluateOtaPolicyTriggersOptionalUpdateBetweenMinAndLatest() {
        val remote = AuroraOtaRemoteInfo(
            minVersionCode = 60L,
            latestVersionCode = 72L,
            latestVersionName = "2.5.0",
            downloadUrl = "https://dl.getauroramodule.my.id/app/aurorax-latest.apk",
        )

        val status = evaluateOtaPolicy(currentVersionCode = 65L, remote = remote)
        val optional = assertIs<AuroraOtaStatus.OptionalUpdate>(status)
        assertEquals(72L, optional.info.latestVersionCode)
    }

    @Test
    fun evaluateOtaPolicyReturnsUpToDateWhenAlreadyLatestOrMissingHttpsUrl() {
        val upToDateRemote = AuroraOtaRemoteInfo(
            minVersionCode = 65L,
            latestVersionCode = 65L,
            latestVersionName = "2.4.0",
            downloadUrl = "https://dl.getauroramodule.my.id/app/aurorax-latest.apk",
        )
        assertEquals(AuroraOtaStatus.UpToDate, evaluateOtaPolicy(65L, upToDateRemote))

        val noUrlRemote = AuroraOtaRemoteInfo(
            minVersionCode = 999L,
            latestVersionCode = 999L,
            downloadUrl = "",
        )
        assertEquals(AuroraOtaStatus.UpToDate, evaluateOtaPolicy(65L, noUrlRemote))

        val httpRemote = AuroraOtaRemoteInfo(
            minVersionCode = 999L,
            latestVersionCode = 999L,
            downloadUrl = "http://dl.getauroramodule.my.id/app/aurorax.apk",
        )
        assertEquals(AuroraOtaStatus.UpToDate, evaluateOtaPolicy(65L, httpRemote))
    }

    @Test
    fun evaluateOtaPolicyDisablesForceUpdateWhenMinVersionCodeIsZero() {
        val remote = AuroraOtaRemoteInfo(
            minVersionCode = 0L,
            latestVersionCode = 80L,
            latestVersionName = "2.6.0",
            downloadUrl = "https://dl.getauroramodule.my.id/app/aurorax-latest.apk",
        )

        assertIs<AuroraOtaStatus.OptionalUpdate>(evaluateOtaPolicy(65L, remote))
    }
}
