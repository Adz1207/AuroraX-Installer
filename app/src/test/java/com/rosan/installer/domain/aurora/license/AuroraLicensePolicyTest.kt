// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.license

import com.rosan.installer.domain.aurora.AuroraAccessGrantType
import com.rosan.installer.domain.aurora.AuroraAccessSnapshot
import com.rosan.installer.domain.aurora.AuroraAccessState
import com.rosan.installer.domain.aurora.evaluateAuroraAccess
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

class AuroraLicensePolicyTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun generateTestKeyPairAndSign(payload: AuroraLicenseTokenPayload): Pair<String, String> {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()

        val payloadJson = json.encodeToString(AuroraLicenseTokenPayload.serializer(), payload)
        val payloadB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(payloadJson.toByteArray(StandardCharsets.UTF_8))

        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(kp.private)
        sig.update(payloadB64.toByteArray(StandardCharsets.UTF_8))
        val sigB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(sig.sign())

        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        return pubB64 to "$payloadB64.$sigB64"
    }

    @Test
    fun verifySignedLicenseTokenValidatesSignatureExpiryGraceAndDeviceBinding() {
        val now = 1_750_000_000_000L
        val payload = AuroraLicenseTokenPayload(
            v = 1,
            key = "AURORA-ABCD-1234-WXYZ",
            maskedKey = "AURORA-****-****-WXYZ",
            deviceId = "device-a",
            sessionId = "session-1",
            issuedAt = now - 1000L,
            expiresAt = now + 30L * 24 * 60 * 60 * 1000L,
            graceUntil = now + 3L * 24 * 60 * 60 * 1000L,
        )
        val (pubB64, token) = generateTestKeyPairAndSign(payload)

        // Valid token on matching device within grace & expiry
        val active = verifySignedLicenseToken(
            token = token,
            expectedDeviceId = "device-a",
            publicKeySpkiB64 = pubB64,
            nowMs = now,
            json = json,
        )
        assertIs<AuroraLicenseResult.Active>(active)
        assertEquals("AURORA-****-****-WXYZ", active.info.maskedKey)
        assertEquals(30, active.info.remainingDays(now))

        // Different device ID -> DEVICE_TRANSFERRED
        val wrongDevice = verifySignedLicenseToken(
            token = token,
            expectedDeviceId = "device-b",
            publicKeySpkiB64 = pubB64,
            nowMs = now,
            json = json,
        )
        assertIs<AuroraLicenseResult.Invalid>(wrongDevice)
        assertEquals(AuroraLicenseErrorType.DEVICE_TRANSFERRED, wrongDevice.errorType)

        // Past 3-day grace window but before subscription expiry -> GRACE_EXPIRED
        val graceExpired = verifySignedLicenseToken(
            token = token,
            expectedDeviceId = "device-a",
            publicKeySpkiB64 = pubB64,
            nowMs = payload.graceUntil + 1L,
            json = json,
        )
        assertIs<AuroraLicenseResult.Invalid>(graceExpired)
        assertEquals(AuroraLicenseErrorType.GRACE_EXPIRED, graceExpired.errorType)

        // Past subscription expiry -> EXPIRED
        val expired = verifySignedLicenseToken(
            token = token,
            expectedDeviceId = "device-a",
            publicKeySpkiB64 = pubB64,
            nowMs = payload.expiresAt + 1L,
            json = json,
        )
        assertIs<AuroraLicenseResult.Invalid>(expired)
        assertEquals(AuroraLicenseErrorType.EXPIRED, expired.errorType)

        // Tampered payload -> INVALID_SIGNATURE
        val tampered = "X${token.drop(1)}"
        val tamperedResult = verifySignedLicenseToken(
            token = tampered,
            expectedDeviceId = "device-a",
            publicKeySpkiB64 = pubB64,
            nowMs = now,
            json = json,
        )
        assertIs<AuroraLicenseResult.Invalid>(tamperedResult)
        assertEquals(AuroraLicenseErrorType.INVALID_SIGNATURE, tamperedResult.errorType)
    }

    @Test
    fun accessSnapshotRequiresVerifiedLicenseForBothMembersAndSubscribers() {
        val paidLicense = AuroraLicenseInfo(
            licenseKey = "AURORA-ABCD-1234-WXYZ",
            maskedKey = "AURORA-****-****-WXYZ",
            tier = "paid",
            deviceId = "dev-1",
            sessionId = "sess-1",
            expiresAtEpochMs = 2_000_000_000_000L,
            graceUntilEpochMs = 1_900_000_000_000L,
            lastVerifiedEpochMs = 1_800_000_000_000L,
        )
        val memberLicense = paidLicense.copy(tier = "member")

        val nonMemberLicensed = AuroraAccessSnapshot(
            activeRootModules = emptyList(),
            isAuroraPackageInstalled = false,
            isAuroraPackageEnabled = false,
            rootAccessGranted = false,
            licenseInfo = paidLicense,
        )
        assertTrue(nonMemberLicensed.isAuthorized)
        assertEquals(AuroraAccessGrantType.LICENSE_KEY, nonMemberLicensed.grantType)
        assertIs<AuroraAccessState.Authorized>(evaluateAuroraAccess(nonMemberLicensed))

        val verifiedMember = AuroraAccessSnapshot(
            activeRootModules = listOf("zygisk_vector"),
            isAuroraPackageInstalled = true,
            isAuroraPackageEnabled = true,
            rootAccessGranted = true,
            licenseInfo = memberLicense,
        )
        assertTrue(verifiedMember.isAuthorized)
        assertEquals(AuroraAccessGrantType.AURORA_MEMBER, verifiedMember.grantType)
        assertIs<AuroraAccessState.Authorized>(evaluateAuroraAccess(verifiedMember))

        val unverifiedInstallOnly = AuroraAccessSnapshot(
            activeRootModules = listOf("zygisk_vector"),
            isAuroraPackageInstalled = true,
            isAuroraPackageEnabled = true,
            rootAccessGranted = true,
            licenseInfo = null,
        )
        assertIs<AuroraAccessState.Denied>(evaluateAuroraAccess(unverifiedInstallOnly))

        val denied = AuroraAccessSnapshot(
            activeRootModules = emptyList(),
            isAuroraPackageInstalled = false,
            isAuroraPackageEnabled = false,
            rootAccessGranted = false,
            licenseError = AuroraLicenseErrorType.EXPIRED,
        )
        assertIs<AuroraAccessState.Denied>(evaluateAuroraAccess(denied))
    }

    @Test
    fun normalizeAndMaskLicenseKeyWorkCleanly() {
        assertEquals("AURORA-ABCD-1234-WXYZ", normalizeLicenseKeyInput("  aurora-abcd-1234-wxyz \n"))
        assertEquals("AURORA-****-****-WXYZ", maskLicenseKey("aurora-abcd-1234-wxyz"))
        assertTrue(AuroraLicenseConfig.LICENSE_PUBLIC_KEY_SPKI_B64.isNotBlank())
    }
}
