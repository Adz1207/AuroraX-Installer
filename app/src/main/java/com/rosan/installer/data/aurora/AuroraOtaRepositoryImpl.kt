// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.data.aurora

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.rosan.installer.BuildConfig
import com.rosan.installer.domain.aurora.ota.AuroraOtaConfig
import com.rosan.installer.domain.aurora.ota.AuroraOtaDownloadState
import com.rosan.installer.domain.aurora.ota.AuroraOtaErrorType
import com.rosan.installer.domain.aurora.ota.AuroraOtaRemoteInfo
import com.rosan.installer.domain.aurora.ota.AuroraOtaRepository
import com.rosan.installer.domain.aurora.ota.AuroraOtaStatus
import com.rosan.installer.domain.aurora.ota.evaluateOtaPolicy
import com.rosan.installer.domain.settings.repository.AppSettingsRepository
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

class AuroraOtaRepositoryImpl(
    private val context: Context,
    private val client: OkHttpClient,
    private val json: Json,
    private val appSettingsRepository: AppSettingsRepository,
) : AuroraOtaRepository {

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val otaJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val otaClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(10L, TimeUnit.SECONDS)
            .readTimeout(15L, TimeUnit.SECONDS)
            .writeTimeout(10L, TimeUnit.SECONDS)
            .build()
    }

    private val downloadClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(20L, TimeUnit.SECONDS)
            .readTimeout(60L, TimeUnit.SECONDS)
            .writeTimeout(20L, TimeUnit.SECONDS)
            .build()
    }

    private val checkMutex = Mutex()
    private var hasCheckedOnline = false

    private val _otaStatus = MutableStateFlow<AuroraOtaStatus>(loadCachedStatus())
    override val otaStatus: StateFlow<AuroraOtaStatus> = _otaStatus.asStateFlow()

    private val _downloadState = MutableStateFlow<AuroraOtaDownloadState>(AuroraOtaDownloadState.Idle)
    override val downloadState: StateFlow<AuroraOtaDownloadState> = _downloadState.asStateFlow()

    override suspend fun checkOtaUpdate(force: Boolean): AuroraOtaStatus = withContext(Dispatchers.IO) {
        if (!force && hasCheckedOnline) {
            return@withContext _otaStatus.value
        }

        checkMutex.withLock {
            if (!force && hasCheckedOnline) {
                return@withLock _otaStatus.value
            }

            val cached = loadCachedStatus()
            val prefsFlow = appSettingsRepository.preferencesFlow.first()
            if (!prefsFlow.allowInternetAccess) {
                Timber.d("checkOtaUpdate: allowInternetAccess is off; using cached status=$cached")
                _otaStatus.value = cached
                return@withLock cached
            }

            try {
                val request = Request.Builder()
                    .url(AuroraOtaConfig.DEFAULT_OTA_URL)
                    .get()
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()

                otaClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Timber.w("checkOtaUpdate: HTTP ${response.code}")
                        _otaStatus.value = cached
                        return@withLock cached
                    }
                    val bodyStr = response.body.string()
                    val parsed = otaJson.decodeFromString<OtaApiResponse>(bodyStr)
                    if (!parsed.ok) {
                        _otaStatus.value = cached
                        return@withLock cached
                    }

                    val remoteInfo = AuroraOtaRemoteInfo(
                        minVersionCode = parsed.minVersionCode,
                        latestVersionCode = parsed.latestVersionCode,
                        latestVersionName = parsed.latestVersionName,
                        downloadUrl = parsed.downloadUrl,
                        sha256 = parsed.sha256,
                        changelog = parsed.changelog,
                        updatedAt = parsed.updatedAt,
                    )
                    saveCachedInfo(remoteInfo)
                    val evaluated = evaluateOtaPolicy(
                        currentVersionCode = currentVersionCode(),
                        remote = remoteInfo,
                    )
                    _otaStatus.value = evaluated
                    hasCheckedOnline = true
                    Timber.i(
                        "checkOtaUpdate: current=${currentVersionCode()}, min=${remoteInfo.minVersionCode}, " +
                            "latest=${remoteInfo.latestVersionCode} -> $evaluated",
                    )
                    evaluated
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "checkOtaUpdate: failed to reach OTA endpoint")
                _otaStatus.value = cached
                cached
            }
        }
    }

    override suspend fun downloadOtaApk(info: AuroraOtaRemoteInfo): AuroraOtaDownloadState =
        withContext(Dispatchers.IO) {
            val allowInternet = appSettingsRepository.preferencesFlow.first().allowInternetAccess
            if (!allowInternet) {
                val err = AuroraOtaDownloadState.Error(AuroraOtaErrorType.INTERNET_DISABLED)
                _downloadState.value = err
                return@withContext err
            }

            val url = info.downloadUrl.trim()
            if (url.isEmpty() || !url.startsWith("https://", ignoreCase = true)) {
                val err = AuroraOtaDownloadState.Error(AuroraOtaErrorType.DOWNLOAD_FAILED)
                _downloadState.value = err
                return@withContext err
            }

            val cacheDir = File(context.cacheDir, AuroraOtaConfig.CACHE_SUBDIR).apply {
                if (!exists()) mkdirs()
            }
            val targetFile = File(cacheDir, AuroraOtaConfig.OTA_APK_FILENAME)
            val tempFile = File(cacheDir, "${AuroraOtaConfig.OTA_APK_FILENAME}.part")

            _downloadState.value = AuroraOtaDownloadState.Downloading(
                bytesRead = 0L,
                totalBytes = -1L,
                progress = null,
            )

            try {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()

                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Timber.e("downloadOtaApk: HTTP ${response.code} for $url")
                        val err = AuroraOtaDownloadState.Error(AuroraOtaErrorType.DOWNLOAD_FAILED)
                        _downloadState.value = err
                        return@withContext err
                    }
                    val body = response.body
                    val totalBytes = body.contentLength()
                    var bytesRead = 0L
                    var lastEmitMs = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                bytesRead += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 100L || (totalBytes > 0L && bytesRead >= totalBytes)) {
                                    lastEmitMs = now
                                    val progress = if (totalBytes > 0L) {
                                        (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        null
                                    }
                                    _downloadState.value = AuroraOtaDownloadState.Downloading(
                                        bytesRead = bytesRead,
                                        totalBytes = totalBytes,
                                        progress = progress,
                                    )
                                }
                            }
                            output.flush()
                        }
                    }
                }

                val expectedSha = info.sha256.trim().lowercase(Locale.ROOT)
                if (expectedSha.isNotEmpty()) {
                    _downloadState.value = AuroraOtaDownloadState.Verifying
                    val actualSha = computeSha256(tempFile)
                    if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                        Timber.e("downloadOtaApk: SHA-256 mismatch expected=$expectedSha actual=$actualSha")
                        val _ = tempFile.delete()
                        val err = AuroraOtaDownloadState.Error(AuroraOtaErrorType.SHA256_MISMATCH)
                        _downloadState.value = err
                        return@withContext err
                    }
                }

                if (targetFile.exists()) {
                    val _ = targetFile.delete()
                }
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    val _ = tempFile.delete()
                }

                val ready = AuroraOtaDownloadState.ReadyToInstall(targetFile.absolutePath)
                _downloadState.value = ready
                ready
            } catch (e: CancellationException) {
                val _ = tempFile.delete()
                _downloadState.value = AuroraOtaDownloadState.Idle
                throw e
            } catch (e: Exception) {
                Timber.e(e, "downloadOtaApk: failed")
                val _ = tempFile.delete()
                val err = AuroraOtaDownloadState.Error(AuroraOtaErrorType.DOWNLOAD_FAILED)
                _downloadState.value = err
                err
            }
        }

    override fun launchOtaInstall(filePath: String): Boolean {
        val file = File(filePath)
        if (!file.isFile) {
            Timber.e("launchOtaInstall: file not found at $filePath")
            _downloadState.value = AuroraOtaDownloadState.Error(AuroraOtaErrorType.INSTALL_LAUNCH_FAILED)
            return false
        }

        return try {
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, file)
            val baseIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            // Prefer a non-self package installer (e.g. Android System Package Installer) so a
            // force-update lock on InstallerActivity never loops back into itself.
            val externalTarget = findExternalInstallerActivity(baseIntent)
            val launchIntent = if (externalTarget != null) {
                Intent(baseIntent).apply {
                    setClassName(externalTarget.first, externalTarget.second)
                }
            } else {
                Intent.createChooser(baseIntent, null).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }

            context.startActivity(launchIntent)
            true
        } catch (e: Exception) {
            Timber.e(e, "launchOtaInstall: failed to launch package installer")
            _downloadState.value = AuroraOtaDownloadState.Error(AuroraOtaErrorType.INSTALL_LAUNCH_FAILED)
            false
        }
    }

    override fun resetDownloadState() {
        _downloadState.value = AuroraOtaDownloadState.Idle
    }

    private fun findExternalInstallerActivity(intent: Intent): Pair<String, String>? {
        val pm = context.packageManager
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        val candidates = resolved
            .mapNotNull { it.activityInfo }
            .filter { it.packageName != context.packageName && it.exported }

        val preferred = candidates.firstOrNull { info ->
            info.packageName.contains("packageinstaller", ignoreCase = true)
        } ?: candidates.firstOrNull()

        return preferred?.let { it.packageName to it.name }
    }

    private fun currentVersionCode(): Long = BuildConfig.VERSION_CODE.toLong()

    private fun loadCachedStatus(): AuroraOtaStatus {
        val raw = prefs.getString(KEY_CACHED_OTA_JSON, null)?.trim().orEmpty()
        if (raw.isEmpty()) return AuroraOtaStatus.UpToDate
        return try {
            val info = json.decodeFromString<AuroraOtaRemoteInfo>(raw)
            evaluateOtaPolicy(currentVersionCode = currentVersionCode(), remote = info)
        } catch (_: Exception) {
            AuroraOtaStatus.UpToDate
        }
    }

    private fun saveCachedInfo(info: AuroraOtaRemoteInfo) {
        try {
            val encoded = json.encodeToString(AuroraOtaRemoteInfo.serializer(), info)
            prefs.edit().putString(KEY_CACHED_OTA_JSON, encoded).apply()
        } catch (e: Exception) {
            Timber.w(e, "Failed to persist cached OTA metadata")
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    @Serializable
    private data class OtaApiResponse(
        val ok: Boolean = false,
        val minVersionCode: Long = 0L,
        val latestVersionCode: Long = 0L,
        val latestVersionName: String = "",
        val downloadUrl: String = "",
        val sha256: String = "",
        val changelog: String = "",
        val updatedAt: Long = 0L,
    )

    companion object {
        private const val PREFS_NAME = "aurora_ota_prefs"
        private const val KEY_CACHED_OTA_JSON = "cached_ota_info_json"
    }
}
