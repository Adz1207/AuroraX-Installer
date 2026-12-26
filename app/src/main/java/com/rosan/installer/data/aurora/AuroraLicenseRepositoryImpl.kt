// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.data.aurora

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.rosan.installer.domain.aurora.license.AuroraLicenseConfig
import com.rosan.installer.domain.aurora.license.AuroraLicenseErrorType
import com.rosan.installer.domain.aurora.license.AuroraLicenseRepository
import com.rosan.installer.domain.aurora.license.AuroraLicenseResult
import com.rosan.installer.domain.aurora.license.AuroraLicenseTokenPayload
import com.rosan.installer.domain.aurora.license.normalizeLicenseKeyInput
import com.rosan.installer.domain.aurora.license.verifySignedLicenseToken
import com.rosan.installer.domain.settings.repository.AppSettingsRepository
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber

class AuroraLicenseRepositoryImpl(
    private val context: Context,
    private val client: OkHttpClient,
    private val json: Json,
    private val appSettingsRepository: AppSettingsRepository,
) : AuroraLicenseRepository {

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val licenseClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(15L, TimeUnit.SECONDS)
            .readTimeout(20L, TimeUnit.SECONDS)
            .writeTimeout(15L, TimeUnit.SECONDS)
            .build()
    }

    @SuppressLint("HardwareIds")
    override fun getDeviceId(): String {
        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty().trim()
        } catch (_: Exception) {
            ""
        }
        val baseId = androidId.ifBlank {
            val saved = prefs.getString(KEY_FALLBACK_DEVICE_ID, null)
            if (!saved.isNullOrBlank()) {
                saved
            } else {
                UUID.randomUUID().toString().also { generated ->
                    prefs.edit().putString(KEY_FALLBACK_DEVICE_ID, generated).apply()
                }
            }
        }
        val fingerprintInput = "$baseId|${Build.BRAND.orEmpty()}|${Build.MODEL.orEmpty()}|${Build.BOARD.orEmpty()}"
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(fingerprintInput.toByteArray(StandardCharsets.UTF_8))
            digest.joinToString("") { byte -> "%02x".format(Locale.ROOT, byte) }.take(32)
        } catch (_: Exception) {
            baseId.take(32)
        }
    }

    override fun getDeviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            model.isBlank() && manufacturer.isBlank() -> "Android Device"
            model.isBlank() -> manufacturer
            manufacturer.isBlank() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "$manufacturer $model"
        }.take(80)
    }

    override suspend fun hasStoredToken(): Boolean = withContext(Dispatchers.IO) {
        !prefs.getString(KEY_SIGNED_TOKEN, null).isNullOrBlank()
    }

    override suspend fun getCachedLicense(nowMs: Long): AuroraLicenseResult? = withContext(Dispatchers.IO) {
        val token = prefs.getString(KEY_SIGNED_TOKEN, null)?.trim().orEmpty()
        if (token.isEmpty()) return@withContext null
        val lastVerified = prefs.getLong(KEY_LAST_VERIFIED_MS, 0L)
        verifySignedLicenseToken(
            token = token,
            expectedDeviceId = getDeviceId(),
            nowMs = nowMs,
            lastVerifiedMs = lastVerified,
            json = json,
        )
    }

    override suspend fun activate(licenseKey: String): AuroraLicenseResult = withContext(Dispatchers.IO) {
        val normalizedKey = normalizeLicenseKeyInput(licenseKey)
        if (normalizedKey.isBlank()) {
            return@withContext AuroraLicenseResult.Invalid(AuroraLicenseErrorType.INVALID_KEY)
        }

        val appPrefs = appSettingsRepository.preferencesFlow.first()
        if (!appPrefs.allowInternetAccess) {
            return@withContext AuroraLicenseResult.Invalid(AuroraLicenseErrorType.INTERNET_DISABLED)
        }

        val requestPayload = json.encodeToString(
            ActivateRequestDto.serializer(),
            ActivateRequestDto(
                licenseKey = normalizedKey,
                deviceId = getDeviceId(),
                deviceName = getDeviceName(),
            ),
        )
        executeLicenseCall(
            endpointPath = "/v1/license/activate",
            requestBodyJson = requestPayload,
            clearOnHardFailure = false,
        )
    }

    override suspend fun verifyOnline(): AuroraLicenseResult = withContext(Dispatchers.IO) {
        val storedToken = prefs.getString(KEY_SIGNED_TOKEN, null)?.trim().orEmpty()
        if (storedToken.isEmpty()) {
            return@withContext AuroraLicenseResult.Invalid(AuroraLicenseErrorType.INVALID_KEY)
        }

        val payload = extractPayloadIgnoringExpiry(storedToken)
            ?: run {
                clearLocalLicenseInternal()
                return@withContext AuroraLicenseResult.Invalid(AuroraLicenseErrorType.INVALID_SIGNATURE)
            }

        val appPrefs = appSettingsRepository.preferencesFlow.first()
        if (!appPrefs.allowInternetAccess) {
            return@withContext getCachedLicense()
                ?: AuroraLicenseResult.Invalid(AuroraLicenseErrorType.INTERNET_DISABLED)
        }

        val requestPayload = json.encodeToString(
            VerifyRequestDto.serializer(),
            VerifyRequestDto(
                licenseKey = payload.key,
                deviceId = getDeviceId(),
                sessionId = payload.sessionId,
                deviceName = getDeviceName(),
            ),
        )

        val result = executeLicenseCall(
            endpointPath = "/v1/license/verify",
            requestBodyJson = requestPayload,
            clearOnHardFailure = true,
        )

        if (result is AuroraLicenseResult.Invalid &&
            (result.errorType == AuroraLicenseErrorType.NETWORK_ERROR || result.errorType == AuroraLicenseErrorType.SERVER_ERROR)
        ) {
            val cached = getCachedLicense()
            if (cached is AuroraLicenseResult.Active) {
                return@withContext cached
            }
            if (cached is AuroraLicenseResult.Invalid && cached.errorType == AuroraLicenseErrorType.GRACE_EXPIRED) {
                return@withContext cached
            }
        }
        result
    }

    override suspend fun deactivate(): Result<Unit> = withContext(Dispatchers.IO) {
        val storedToken = prefs.getString(KEY_SIGNED_TOKEN, null)?.trim().orEmpty()
        val payload = if (storedToken.isNotEmpty()) extractPayloadIgnoringExpiry(storedToken) else null
        val allowInternet = runCatching { appSettingsRepository.preferencesFlow.first().allowInternetAccess }
            .getOrDefault(false)

        if (payload != null && allowInternet) {
            try {
                val requestJson = json.encodeToString(
                    DeactivateRequestDto.serializer(),
                    DeactivateRequestDto(
                        licenseKey = payload.key,
                        deviceId = getDeviceId(),
                        sessionId = payload.sessionId,
                    ),
                )
                val request = Request.Builder()
                    .url("${AuroraLicenseConfig.DEFAULT_LICENSE_API_BASE_URL}/v1/license/deactivate")
                    .post(requestJson.toRequestBody(JSON_MEDIA_TYPE))
                    .header("Accept", "application/json")
                    .build()
                licenseClient.newCall(request).execute().close()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Best-effort license deactivation network call failed")
            }
        }

        clearLocalLicenseInternal()
        Result.success(Unit)
    }

    override suspend fun clearLocalLicense() = withContext(Dispatchers.IO) {
        clearLocalLicenseInternal()
    }

    private fun clearLocalLicenseInternal() {
        prefs.edit()
            .remove(KEY_SIGNED_TOKEN)
            .remove(KEY_LAST_VERIFIED_MS)
            .apply()
    }

    private fun executeLicenseCall(
        endpointPath: String,
        requestBodyJson: String,
        clearOnHardFailure: Boolean,
    ): AuroraLicenseResult {
        val url = "${AuroraLicenseConfig.DEFAULT_LICENSE_API_BASE_URL}$endpointPath"
        val request = Request.Builder()
            .url(url)
            .post(requestBodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")
            .build()

        return try {
            licenseClient.newCall(request).execute().use { response ->
                val rawBody = response.body.string()
                val dto = try {
                    json.decodeFromString<LicenseApiResponseDto>(rawBody)
                } catch (_: Exception) {
                    null
                }

                if (response.isSuccessful && dto?.ok == true && !dto.token.isNullOrBlank()) {
                    val now = System.currentTimeMillis()
                    val verified = verifySignedLicenseToken(
                        token = dto.token,
                        expectedDeviceId = getDeviceId(),
                        nowMs = now,
                        lastVerifiedMs = now,
                        json = json,
                    )
                    if (verified is AuroraLicenseResult.Active) {
                        prefs.edit()
                            .putString(KEY_SIGNED_TOKEN, dto.token)
                            .putLong(KEY_LAST_VERIFIED_MS, now)
                            .apply()
                        return verified.copy(
                            transferredFromOtherDevice = dto.transferredFromOtherDevice == true,
                        )
                    }
                    return verified
                }

                val mappedError = mapServerErrorCode(dto?.error, response.code)
                if (clearOnHardFailure && mappedError in HARD_INVALIDATION_ERRORS) {
                    clearLocalLicenseInternal()
                }
                val detail = dto?.activeDeviceName?.takeIf { it.isNotBlank() }
                    ?: dto?.error?.takeIf { it.isNotBlank() }
                    ?: "HTTP ${response.code}"
                AuroraLicenseResult.Invalid(mappedError, detail)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Timber.w(e, "Network error calling $endpointPath")
            AuroraLicenseResult.Invalid(AuroraLicenseErrorType.NETWORK_ERROR, e.message)
        } catch (e: Exception) {
            Timber.e(e, "Unexpected error calling $endpointPath")
            AuroraLicenseResult.Invalid(AuroraLicenseErrorType.SERVER_ERROR, e.message)
        }
    }

    private fun extractPayloadIgnoringExpiry(token: String): AuroraLicenseTokenPayload? {
        val parts = token.split('.')
        if (parts.size != 2 || parts[0].isBlank()) return null
        return try {
            val decoded = String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8)
            json.decodeFromString<AuroraLicenseTokenPayload>(decoded)
        } catch (_: Exception) {
            null
        }
    }

    private fun mapServerErrorCode(errorCode: String?, httpCode: Int): AuroraLicenseErrorType = when (errorCode?.uppercase(Locale.ROOT)) {
        "INVALID_KEY", "MISSING_PARAMETERS", "INVALID_REQUEST" -> AuroraLicenseErrorType.INVALID_KEY
        "REVOKED" -> AuroraLicenseErrorType.REVOKED
        "EXPIRED" -> AuroraLicenseErrorType.EXPIRED
        "DEVICE_TRANSFERRED" -> AuroraLicenseErrorType.DEVICE_TRANSFERRED
        else -> if (httpCode in 500..599) AuroraLicenseErrorType.SERVER_ERROR else AuroraLicenseErrorType.SERVER_ERROR
    }

    @Serializable
    private data class ActivateRequestDto(
        val licenseKey: String,
        val deviceId: String,
        val deviceName: String,
    )

    @Serializable
    private data class VerifyRequestDto(
        val licenseKey: String,
        val deviceId: String,
        val sessionId: String,
        val deviceName: String,
    )

    @Serializable
    private data class DeactivateRequestDto(
        val licenseKey: String,
        val deviceId: String,
        val sessionId: String,
    )

    @Serializable
    private data class LicenseApiResponseDto(
        val ok: Boolean = false,
        val token: String? = null,
        val error: String? = null,
        val transferredFromOtherDevice: Boolean? = null,
        val activeDeviceName: String? = null,
    )

    companion object {
        private const val PREFS_NAME = "aurora_license_store"
        private const val KEY_SIGNED_TOKEN = "signed_token"
        private const val KEY_LAST_VERIFIED_MS = "last_verified_ms"
        private const val KEY_FALLBACK_DEVICE_ID = "fallback_device_id"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val HARD_INVALIDATION_ERRORS = setOf(
            AuroraLicenseErrorType.INVALID_KEY,
            AuroraLicenseErrorType.REVOKED,
            AuroraLicenseErrorType.EXPIRED,
            AuroraLicenseErrorType.DEVICE_TRANSFERRED,
        )
    }
}
