// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.aurora.license

import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale
import kotlin.math.ceil
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

object AuroraLicenseConfig {
    const val DEFAULT_LICENSE_API_BASE_URL: String = "https://api.getauroramodule.my.id"
    const val LICENSE_PUBLIC_KEY_SPKI_B64: String =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEeqzjxqgGlYnmxIHJYjJyQViP60l4TzAnWB2TBCKeP/cLuUPMhfd6uHSgEfLQ5Yz/XCPdl2/mT4ShtatbWpGeGA=="
    const val GRACE_PERIOD_MS: Long = 3L * 24L * 60L * 60L * 1000L
    const val ONLINE_REVERIFY_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L
    private const val DAY_MS: Double = 24.0 * 60.0 * 60.0 * 1000.0

    fun computeRemainingDays(expiresAtEpochMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        val diff = expiresAtEpochMs - nowMs
        if (diff <= 0L) return 0
        return ceil(diff / DAY_MS).toInt().coerceAtLeast(1)
    }
}

@Serializable
data class AuroraLicenseTokenPayload(
    val v: Int = 1,
    val key: String,
    val maskedKey: String = "",
    val tier: String = "paid",
    val deviceId: String,
    val sessionId: String,
    val issuedAt: Long = 0L,
    val expiresAt: Long,
    val graceUntil: Long,
)

data class AuroraLicenseInfo(
    val licenseKey: String,
    val maskedKey: String,
    val tier: String = "paid",
    val deviceId: String,
    val sessionId: String,
    val expiresAtEpochMs: Long,
    val graceUntilEpochMs: Long,
    val lastVerifiedEpochMs: Long,
) {
    val isMemberTier: Boolean
        get() = tier.equals("member", ignoreCase = true)

    fun remainingDays(nowMs: Long = System.currentTimeMillis()): Int =
        AuroraLicenseConfig.computeRemainingDays(expiresAtEpochMs, nowMs)

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs >= expiresAtEpochMs

    fun isGraceExpired(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs >= graceUntilEpochMs
}

enum class AuroraLicenseErrorType {
    INVALID_KEY,
    REVOKED,
    EXPIRED,
    DEVICE_TRANSFERRED,
    GRACE_EXPIRED,
    INVALID_SIGNATURE,
    INTERNET_DISABLED,
    NETWORK_ERROR,
    SERVER_ERROR,
}

sealed interface AuroraLicenseResult {
    data class Active(
        val info: AuroraLicenseInfo,
        val transferredFromOtherDevice: Boolean = false,
    ) : AuroraLicenseResult

    data class Invalid(
        val errorType: AuroraLicenseErrorType,
        val detail: String? = null,
    ) : AuroraLicenseResult
}

fun normalizeLicenseKeyInput(raw: String): String =
    raw.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), "")

fun maskLicenseKey(key: String): String {
    val clean = normalizeLicenseKeyInput(key)
    if (clean.length < 10) return "****"
    return "${clean.take(7)}****-****-${clean.takeLast(4)}"
}

fun verifySignedLicenseToken(
    token: String,
    expectedDeviceId: String,
    publicKeySpkiB64: String = AuroraLicenseConfig.LICENSE_PUBLIC_KEY_SPKI_B64,
    nowMs: Long = System.currentTimeMillis(),
    lastVerifiedMs: Long = nowMs,
    json: Json = Json { ignoreUnknownKeys = true },
): AuroraLicenseResult {
    val parts = token.trim().split('.')
    if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
        return AuroraLicenseResult.Invalid(AuroraLicenseErrorType.INVALID_SIGNATURE, "Malformed token")
    }
    val payloadB64Url = parts[0]
    val sigB64Url = parts[1]

    val signatureValid = try {
        val pubBytes = Base64.getDecoder().decode(publicKeySpkiB64.trim())
        val publicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubBytes))
        val sigBytes = Base64.getUrlDecoder().decode(sigB64Url)
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(publicKey)
        verifier.update(payloadB64Url.toByteArray(StandardCharsets.UTF_8))
        verifier.verify(sigBytes)
    } catch (e: Exception) {
        return AuroraLicenseResult.Invalid(AuroraLicenseErrorType.INVALID_SIGNATURE, e.message)
    }

    if (!signatureValid) {
        return AuroraLicenseResult.Invalid(AuroraLicenseErrorType.INVALID_SIGNATURE, "Signature verification failed")
    }

    val payload = try {
        val decodedJson = String(Base64.getUrlDecoder().decode(payloadB64Url), StandardCharsets.UTF_8)
        json.decodeFromString<AuroraLicenseTokenPayload>(decodedJson)
    } catch (e: Exception) {
        return AuroraLicenseResult.Invalid(AuroraLicenseErrorType.INVALID_SIGNATURE, e.message)
    }

    if (payload.deviceId != expectedDeviceId) {
        return AuroraLicenseResult.Invalid(AuroraLicenseErrorType.DEVICE_TRANSFERRED)
    }
    if (nowMs >= payload.expiresAt) {
        return AuroraLicenseResult.Invalid(AuroraLicenseErrorType.EXPIRED)
    }
    if (nowMs >= payload.graceUntil) {
        return AuroraLicenseResult.Invalid(AuroraLicenseErrorType.GRACE_EXPIRED)
    }

    return AuroraLicenseResult.Active(
        info = AuroraLicenseInfo(
            licenseKey = payload.key,
            maskedKey = payload.maskedKey.ifBlank { maskLicenseKey(payload.key) },
            tier = payload.tier.ifBlank { "paid" },
            deviceId = payload.deviceId,
            sessionId = payload.sessionId,
            expiresAtEpochMs = payload.expiresAt,
            graceUntilEpochMs = payload.graceUntil,
            lastVerifiedEpochMs = lastVerifiedMs.coerceAtLeast(payload.issuedAt),
        ),
    )
}
