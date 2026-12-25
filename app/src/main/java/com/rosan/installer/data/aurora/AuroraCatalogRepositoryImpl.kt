// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.data.aurora

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.content.pm.PackageInfoCompat
import com.rosan.installer.domain.aurora.catalog.AuroraCatalog
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogConfig
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogErrorType
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogException
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogRepository
import com.rosan.installer.domain.aurora.catalog.AuroraDownloadState
import com.rosan.installer.domain.aurora.catalog.DeviceEnvironmentSnapshot
import com.rosan.installer.domain.aurora.catalog.InstalledPackageStatus
import com.rosan.installer.domain.aurora.catalog.InstalledRootModuleStatus
import com.rosan.installer.domain.aurora.catalog.resolveCatalogUrlWithProxy
import com.rosan.installer.domain.engine.provider.InstalledModuleInfoProvider
import com.rosan.installer.domain.settings.model.config.Authorizer
import com.rosan.installer.domain.settings.model.config.ConfigModel
import com.rosan.installer.domain.settings.model.preferences.RootMode
import com.rosan.installer.domain.settings.repository.AppSettingsRepository
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

class AuroraCatalogRepositoryImpl(
    private val context: Context,
    private val client: OkHttpClient,
    private val json: Json,
    private val appSettingsRepository: AppSettingsRepository,
    private val installedModuleInfoProvider: InstalledModuleInfoProvider,
) : AuroraCatalogRepository {
    private val fetchMutex = Mutex()
    private var cachedCatalog: AuroraCatalog? = null

    private val downloadClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(20L, TimeUnit.SECONDS)
            .readTimeout(60L, TimeUnit.SECONDS)
            .writeTimeout(60L, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun fetchCatalog(force: Boolean): Result<AuroraCatalog> = withContext(Dispatchers.IO) {
        val prefs = appSettingsRepository.preferencesFlow.first()
        if (!prefs.allowInternetAccess) {
            return@withContext Result.failure(
                AuroraCatalogException(
                    errorType = AuroraCatalogErrorType.INTERNET_DISABLED,
                    message = "Internet access is disabled in app settings.",
                ),
            )
        }

        fetchMutex.withLock {
            if (!force) {
                cachedCatalog?.let { return@withLock Result.success(it) }
            }

            val resolvedUrl = resolveCatalogUrlWithProxy(
                rawUrl = AuroraCatalogConfig.DEFAULT_CATALOG_URL,
                channel = prefs.githubUpdateChannel,
                customProxyUrl = prefs.customGithubProxyUrl,
            )

            try {
                val request = Request.Builder()
                    .url(resolvedUrl)
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()

                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withLock Result.failure(
                            AuroraCatalogException(
                                errorType = AuroraCatalogErrorType.HTTP_ERROR,
                                message = "HTTP ${response.code}",
                            ),
                        )
                    }
                    val bodyString = response.body.string()
                    val parsed = json.decodeFromString<AuroraCatalog>(bodyString)
                    cachedCatalog = parsed
                    Result.success(parsed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SerializationException) {
                Timber.e(e, "Failed to parse Aurora catalog JSON")
                Result.failure(
                    AuroraCatalogException(
                        errorType = AuroraCatalogErrorType.INVALID_CATALOG,
                        message = e.message,
                        cause = e,
                    ),
                )
            } catch (e: IllegalArgumentException) {
                Timber.e(e, "Invalid Aurora catalog URL: $resolvedUrl")
                Result.failure(
                    AuroraCatalogException(
                        errorType = AuroraCatalogErrorType.INVALID_URL,
                        message = e.message,
                        cause = e,
                    ),
                )
            } catch (e: IOException) {
                Timber.e(e, "Network error while fetching Aurora catalog")
                Result.failure(
                    AuroraCatalogException(
                        errorType = AuroraCatalogErrorType.NETWORK_ERROR,
                        message = e.message,
                        cause = e,
                    ),
                )
            }
        }
    }

    override fun queryInstalledStatus(packageName: String): InstalledPackageStatus = try {
        val packageInfo = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
            }

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }

            else -> {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            }
        }
        val signers = extractSigningCertSha256s(packageInfo)
        InstalledPackageStatus(
            isInstalled = true,
            versionName = packageInfo.versionName,
            versionCode = PackageInfoCompat.getLongVersionCode(packageInfo),
            signingCertSha256s = signers,
        )
    } catch (_: PackageManager.NameNotFoundException) {
        InstalledPackageStatus(isInstalled = false)
    } catch (e: Exception) {
        Timber.w(e, "Failed to query package info for $packageName")
        InstalledPackageStatus(isInstalled = false)
    }

    private fun extractSigningCertSha256s(packageInfo: android.content.pm.PackageInfo): Set<String> {
        val rawSigners = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = packageInfo.signingInfo
            buildList {
                info?.apkContentsSigners?.let { val _ = addAll(it) }
                info?.signingCertificateHistory?.let { val _ = addAll(it) }
            }
        } else {
            @Suppress("DEPRECATION")
            packageInfo.signatures?.toList().orEmpty()
        }
        return rawSigners.mapNotNull { signature ->
            try {
                val digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                digest.joinToString("") { byte -> "%02x".format(Locale.ROOT, byte) }
            } catch (_: Exception) {
                null
            }
        }.toSet()
    }

    override suspend fun queryDeviceEnvironment(rootMode: RootMode): DeviceEnvironmentSnapshot =
        withContext(Dispatchers.IO) {
            val supportedAbis = Build.SUPPORTED_ABIS.filter { it.isNotBlank() }
            val primaryAbi = supportedAbis.firstOrNull().orEmpty()
            val installedModules = if (rootMode != RootMode.None) {
                try {
                    val prefs = appSettingsRepository.preferencesFlow.first()
                    val queryAuthorizer = when (prefs.authorizer) {
                        Authorizer.Customize, Authorizer.Shizuku -> prefs.authorizer
                        else -> Authorizer.Root
                    }
                    val config = ConfigModel.default.copy(
                        authorizer = queryAuthorizer,
                        customizeAuthorizer = prefs.customizeAuthorizer,
                    )
                    installedModuleInfoProvider.list(config, rootMode)
                        .associate { info ->
                            info.id.trim().lowercase(Locale.ROOT) to InstalledRootModuleStatus(
                                id = info.id,
                                versionName = info.version,
                                versionCode = info.versionCode,
                                enabled = info.enabled ?: true,
                            )
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.d(e, "Unable to query installed root modules for catalog environment")
                    emptyMap()
                }
            } else {
                emptyMap()
            }

            DeviceEnvironmentSnapshot(
                rootMode = rootMode,
                primaryAbi = primaryAbi,
                supportedAbis = supportedAbis,
                androidSdk = Build.VERSION.SDK_INT,
                androidRelease = Build.VERSION.RELEASE.orEmpty(),
                installedModules = installedModules,
            )
        }

    override fun getCachedFilePath(fileName: String, expectedSha256: String?): String? {
        val file = File(cacheDir(), fileName)
        if (!file.isFile || file.length() <= 0L) return null
        val normalizedExpected = expectedSha256?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalizedExpected.isNotEmpty()) {
            val actual = computeFileSha256(file) ?: return null
            if (actual != normalizedExpected) {
                val _ = file.delete()
                return null
            }
        }
        return file.absolutePath
    }

    override fun downloadPackage(
        downloadUrl: String,
        fileName: String,
        expectedSha256: String?,
    ): Flow<AuroraDownloadState> = flow {
        val prefs = appSettingsRepository.preferencesFlow.first()
        if (!prefs.allowInternetAccess) {
            emit(AuroraDownloadState.Error(AuroraCatalogErrorType.INTERNET_DISABLED))
            return@flow
        }

        val resolvedUrl = resolveCatalogUrlWithProxy(
            rawUrl = downloadUrl,
            channel = prefs.githubUpdateChannel,
            customProxyUrl = prefs.customGithubProxyUrl,
        )
        if (!resolvedUrl.startsWith("https://", ignoreCase = true) &&
            !resolvedUrl.startsWith("http://", ignoreCase = true)
        ) {
            emit(AuroraDownloadState.Error(AuroraCatalogErrorType.INVALID_URL, resolvedUrl))
            return@flow
        }

        val targetDir = cacheDir()
        if (!targetDir.exists() && !targetDir.mkdirs() && !targetDir.isDirectory) {
            emit(AuroraDownloadState.Error(AuroraCatalogErrorType.STORAGE_ERROR, "Cannot create cache directory"))
            return@flow
        }

        val targetFile = File(targetDir, fileName)
        val partFile = File(targetDir, "$fileName.part")
        if (partFile.exists()) {
            val _ = partFile.delete()
        }

        val request = try {
            Request.Builder()
                .url(resolvedUrl)
                .build()
        } catch (e: IllegalArgumentException) {
            emit(AuroraDownloadState.Error(AuroraCatalogErrorType.INVALID_URL, e.message))
            return@flow
        }

        val call = downloadClient.newCall(request)
        val completionHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                call.cancel()
            }
        }

        emit(AuroraDownloadState.Downloading(downloadedBytes = 0L, totalBytes = -1L, progress = -1f))

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    emit(AuroraDownloadState.Error(AuroraCatalogErrorType.HTTP_ERROR, "HTTP ${response.code}"))
                    return@flow
                }

                val body = response.body
                val totalBytes = body.contentLength()
                val normalizedExpected = expectedSha256?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val digest = if (normalizedExpected.isNotEmpty()) MessageDigest.getInstance("SHA-256") else null

                val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                var downloaded = 0L
                var lastEmitTime = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            if (!currentCoroutineContext().isActive) {
                                throw CancellationException("Download cancelled")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest?.update(buffer, 0, read)
                            downloaded += read

                            val now = SystemClock.elapsedRealtime()
                            if (now - lastEmitTime >= PROGRESS_EMIT_INTERVAL_MS || (totalBytes > 0 && downloaded >= totalBytes)) {
                                lastEmitTime = now
                                val progress = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    -1f
                                }
                                emit(
                                    AuroraDownloadState.Downloading(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        progress = progress,
                                    ),
                                )
                            }
                        }
                        output.flush()
                    }
                }

                if (normalizedExpected.isNotEmpty() && digest != null) {
                    emit(AuroraDownloadState.Verifying)
                    val actualHash = digest.digest().joinToString("") { byte ->
                        "%02x".format(Locale.ROOT, byte)
                    }
                    if (actualHash != normalizedExpected) {
                        val _ = partFile.delete()
                        Timber.e("Checksum mismatch for $fileName: expected=$normalizedExpected actual=$actualHash")
                        emit(AuroraDownloadState.Error(AuroraCatalogErrorType.CHECKSUM_MISMATCH))
                        return@flow
                    }
                }

                if (targetFile.exists()) {
                    val _ = targetFile.delete()
                }
                if (!partFile.renameTo(targetFile)) {
                    val _ = partFile.copyTo(targetFile, overwrite = true)
                    val _ = partFile.delete()
                }

                emit(
                    AuroraDownloadState.Ready(
                        filePath = targetFile.absolutePath,
                        fileName = fileName,
                        savedToDownloads = false,
                    ),
                )
            }
        } catch (e: CancellationException) {
            val _ = partFile.delete()
            throw e
        } catch (e: IOException) {
            val _ = partFile.delete()
            Timber.e(e, "Network/IO error while downloading $fileName")
            emit(AuroraDownloadState.Error(AuroraCatalogErrorType.NETWORK_ERROR, e.message))
        } catch (e: Exception) {
            val _ = partFile.delete()
            Timber.e(e, "Unexpected error while downloading $fileName")
            emit(AuroraDownloadState.Error(AuroraCatalogErrorType.STORAGE_ERROR, e.message))
        } finally {
            completionHandle.dispose()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun saveToPublicDownloads(
        cacheFilePath: String,
        fileName: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val sourceFile = File(cacheFilePath)
        if (!sourceFile.isFile) {
            return@withContext Result.failure(
                AuroraCatalogException(AuroraCatalogErrorType.STORAGE_ERROR, "Downloaded file not found"),
            )
        }

        try {
            val mimeType = mimeTypeForFileName(fileName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/${AuroraCatalogConfig.DOWNLOADS_SUBDIR}"
                val contentValues = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }

                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                    ?: return@withContext Result.failure(
                        AuroraCatalogException(AuroraCatalogErrorType.STORAGE_ERROR, "Failed to create MediaStore entry"),
                    )

                try {
                    resolver.openOutputStream(uri)?.use { output ->
                        FileInputStream(sourceFile).use { input ->
                            val _ = input.copyTo(output, DOWNLOAD_BUFFER_SIZE)
                        }
                    } ?: throw IOException("Failed to open MediaStore output stream")

                    val doneValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    val _ = resolver.update(uri, doneValues, null, null)
                    Result.success("$relativePath/$fileName")
                } catch (e: Exception) {
                    val _ = resolver.delete(uri, null, null)
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val downloadsRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val destDir = File(downloadsRoot, AuroraCatalogConfig.DOWNLOADS_SUBDIR)
                if (!destDir.exists() && !destDir.mkdirs() && !destDir.isDirectory) {
                    return@withContext Result.failure(
                        AuroraCatalogException(AuroraCatalogErrorType.STORAGE_ERROR, "Cannot create Downloads folder"),
                    )
                }
                val destFile = File(destDir, fileName)
                val _ = sourceFile.copyTo(destFile, overwrite = true)
                Result.success(destFile.absolutePath)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to save $fileName to Downloads")
            Result.failure(
                AuroraCatalogException(AuroraCatalogErrorType.STORAGE_ERROR, e.message, e),
            )
        }
    }

    private fun cacheDir(): File = File(context.cacheDir, AuroraCatalogConfig.CACHE_SUBDIR)

    private fun computeFileSha256(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { byte -> "%02x".format(Locale.ROOT, byte) }
    } catch (e: Exception) {
        Timber.w(e, "Failed to compute SHA-256 for ${file.name}")
        null
    }

    companion object {
        private const val DOWNLOAD_BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_EMIT_INTERVAL_MS = 100L

        internal fun mimeTypeForFileName(fileName: String): String = when {
            fileName.endsWith(".apk", ignoreCase = true) -> "application/vnd.android.package-archive"
            fileName.endsWith(".zip", ignoreCase = true) -> "application/zip"
            else -> "application/octet-stream"
        }
    }
}
