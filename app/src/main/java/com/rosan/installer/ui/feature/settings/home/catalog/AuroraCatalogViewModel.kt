// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.ui.feature.settings.home.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rosan.installer.R
import com.rosan.installer.domain.aurora.catalog.AuroraCatalog
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogErrorType
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogException
import com.rosan.installer.domain.aurora.catalog.AuroraCatalogRepository
import com.rosan.installer.domain.aurora.catalog.AuroraDownloadState
import com.rosan.installer.domain.aurora.catalog.buildDownloadFileName
import com.rosan.installer.domain.aurora.catalog.evaluateInstalledSignature
import com.rosan.installer.domain.aurora.catalog.evaluateModuleStatus
import com.rosan.installer.domain.aurora.catalog.evaluateRootModuleCompatibility
import com.rosan.installer.domain.aurora.catalog.evaluateRootModuleInstallStatus
import com.rosan.installer.domain.aurora.catalog.evaluateTargetStatus
import com.rosan.installer.domain.aurora.catalog.rootModuleSortPriority
import com.rosan.installer.domain.device.provider.DeviceCapabilityProvider
import com.rosan.installer.domain.settings.model.preferences.RootMode
import com.rosan.installer.domain.settings.repository.AppSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AuroraCatalogViewModel(
    private val catalogRepository: AuroraCatalogRepository,
    private val appSettingsRepository: AppSettingsRepository,
    private val deviceCapabilityProvider: DeviceCapabilityProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(AuroraCatalogUiState())
    val state: StateFlow<AuroraCatalogUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<AuroraCatalogEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<AuroraCatalogEvent> = _events.asSharedFlow()

    private var currentCatalog: AuroraCatalog? = null
    private var currentRootMode: RootMode = deviceCapabilityProvider.rootModeFlow.value
    private val downloadStates = mutableMapOf<String, AuroraDownloadState>()
    private val activeDownloadJobs = mutableMapOf<String, Job>()
    private var fetchJob: Job? = null

    init {
        viewModelScope.launch {
            appSettingsRepository.preferencesFlow.collect { prefs ->
                val wasInternetAllowed = _state.value.isInternetAllowed
                _state.update {
                    it.copy(
                        isInternetAllowed = prefs.allowInternetAccess,
                        activeAuthorizer = prefs.authorizer,
                        isModuleFlashEnabled = prefs.labRootEnableModuleFlash,
                        error = if (!prefs.allowInternetAccess) null else it.error,
                    )
                }
                if (prefs.allowInternetAccess && (!wasInternetAllowed || currentCatalog == null)) {
                    loadCatalog(force = false)
                }
            }
        }
        viewModelScope.launch {
            deviceCapabilityProvider.rootModeFlow.collect { detectedRoot ->
                val changed = currentRootMode != detectedRoot
                currentRootMode = detectedRoot
                if (changed) {
                    val catalog = currentCatalog
                    if (catalog != null) {
                        rebuildUiItems(catalog)
                    } else {
                        val env = catalogRepository.queryDeviceEnvironment(detectedRoot)
                        _state.update { it.copy(deviceEnvironment = env) }
                    }
                }
            }
        }
    }

    fun dispatch(action: AuroraCatalogAction) {
        when (action) {
            is AuroraCatalogAction.LoadCatalog -> loadCatalog(force = action.force)
            AuroraCatalogAction.RefreshInstalledStatuses -> refreshInstalledStatuses()
            is AuroraCatalogAction.DownloadAndInstall -> startDownload(
                itemId = action.itemId,
                downloadUrl = action.downloadUrl,
                packageName = action.packageName,
                versionName = action.versionName,
                format = action.format,
                sha256 = action.sha256,
                autoInstall = true,
                autoSaveToDownloads = false,
            )

            is AuroraCatalogAction.DownloadAndSave -> startDownload(
                itemId = action.itemId,
                downloadUrl = action.downloadUrl,
                packageName = action.packageName,
                versionName = action.versionName,
                format = action.format,
                sha256 = action.sha256,
                autoInstall = false,
                autoSaveToDownloads = true,
            )

            is AuroraCatalogAction.CancelDownload -> cancelDownload(action.itemId)
            is AuroraCatalogAction.InstallReadyFile -> {
                val _ = _events.tryEmit(AuroraCatalogEvent.LaunchInstaller(action.filePath, action.format))
            }

            is AuroraCatalogAction.SaveReadyFile -> saveReadyFile(
                itemId = action.itemId,
                filePath = action.filePath,
                fileName = action.fileName,
            )
        }
    }

    private fun loadCatalog(force: Boolean) {
        if (!_state.value.isInternetAllowed) {
            _state.update { it.copy(isLoading = false, error = null, errorDetail = null) }
            return
        }
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null, errorDetail = null) }
            val result = catalogRepository.fetchCatalog(force = force)
            result.fold(
                onSuccess = { catalog ->
                    currentCatalog = catalog
                    rebuildUiItems(catalog)
                    _state.update { it.copy(isLoading = false, error = null, errorDetail = null) }
                },
                onFailure = { throwable ->
                    val catalogException = throwable as? AuroraCatalogException
                    val errorType = catalogException?.errorType ?: AuroraCatalogErrorType.NETWORK_ERROR
                    _state.update {
                        it.copy(
                            isLoading = false,
                            error = errorType,
                            errorDetail = throwable.message,
                        )
                    }
                },
            )
        }
    }

    private fun refreshInstalledStatuses() {
        val catalog = currentCatalog ?: return
        viewModelScope.launch {
            rebuildUiItems(catalog)
        }
    }

    private suspend fun rebuildUiItems(catalog: AuroraCatalog) {
        val (deviceEnv, moduleItem, targetItems, rootModuleItems) = withContext(Dispatchers.IO) {
            val env = catalogRepository.queryDeviceEnvironment(currentRootMode)

            val module = catalog.module?.let { entry ->
                val installed = catalogRepository.queryInstalledStatus(entry.packageName)
                val status = evaluateModuleStatus(entry, installed)
                val signatureStatus = evaluateInstalledSignature(entry.signingCertSha256, installed)
                val downloadState = resolveExistingDownloadState(
                    itemId = entry.id,
                    packageName = entry.packageName,
                    versionName = entry.versionName,
                    format = entry.format,
                    sha256 = entry.sha256,
                )
                AuroraModuleUiItem(
                    entry = entry,
                    installed = installed,
                    status = status,
                    signatureStatus = signatureStatus,
                    downloadState = downloadState,
                )
            }

            val targets = catalog.targets.map { entry ->
                val installed = catalogRepository.queryInstalledStatus(entry.packageName)
                val status = evaluateTargetStatus(entry, installed)
                val signatureStatus = evaluateInstalledSignature(entry.signingCertSha256, installed)
                val downloadState = resolveExistingDownloadState(
                    itemId = entry.id,
                    packageName = entry.packageName,
                    versionName = entry.recommendedVersionName,
                    format = entry.format,
                    sha256 = entry.sha256,
                )
                AuroraTargetUiItem(
                    entry = entry,
                    installed = installed,
                    status = status,
                    signatureStatus = signatureStatus,
                    downloadState = downloadState,
                )
            }

            val rootModules = catalog.rootModules
                .mapIndexed { originalIndex, entry ->
                    val compatibility = evaluateRootModuleCompatibility(entry, env)
                    val (installStatus, installedInfo) = evaluateRootModuleInstallStatus(entry, env)
                    val downloadState = resolveExistingDownloadState(
                        itemId = entry.id,
                        packageName = entry.moduleId.ifBlank { entry.id },
                        versionName = entry.versionName,
                        format = entry.format,
                        sha256 = entry.sha256,
                    )
                    originalIndex to AuroraRootModuleUiItem(
                        entry = entry,
                        compatibility = compatibility,
                        installStatus = installStatus,
                        installedInfo = installedInfo,
                        downloadState = downloadState,
                    )
                }
                .sortedWith(
                    compareBy<Pair<Int, AuroraRootModuleUiItem>>(
                        { rootModuleSortPriority(it.second.compatibility) },
                        { it.first },
                    ),
                )
                .map { it.second }

            Quadruple(env, module, targets, rootModules)
        }

        _state.update {
            it.copy(
                deviceEnvironment = deviceEnv,
                updatedAt = catalog.updatedAt,
                moduleItem = moduleItem,
                targetItems = targetItems,
                rootModuleItems = rootModuleItems,
            )
        }
    }

    private fun resolveExistingDownloadState(
        itemId: String,
        packageName: String,
        versionName: String,
        format: String,
        sha256: String?,
    ): AuroraDownloadState {
        val current = downloadStates[itemId]
        if (current is AuroraDownloadState.Downloading || current is AuroraDownloadState.Verifying) {
            return current
        }
        val fileName = buildDownloadFileName(packageName, versionName, format)
        val cachedPath = catalogRepository.getCachedFilePath(fileName, sha256)
        return if (cachedPath != null) {
            val saved = (current as? AuroraDownloadState.Ready)?.savedToDownloads ?: false
            AuroraDownloadState.Ready(
                filePath = cachedPath,
                fileName = fileName,
                savedToDownloads = saved,
            ).also { downloadStates[itemId] = it }
        } else {
            current ?: AuroraDownloadState.Idle
        }
    }

    private fun startDownload(
        itemId: String,
        downloadUrl: String,
        packageName: String,
        versionName: String,
        format: String,
        sha256: String?,
        autoInstall: Boolean,
        autoSaveToDownloads: Boolean,
    ) {
        if (activeDownloadJobs[itemId]?.isActive == true) return

        val fileName = buildDownloadFileName(packageName, versionName, format)

        activeDownloadJobs[itemId] = viewModelScope.launch {
            val cachedPath = withContext(Dispatchers.IO) {
                catalogRepository.getCachedFilePath(fileName, sha256)
            }
            if (cachedPath != null) {
                val readyState = AuroraDownloadState.Ready(
                    filePath = cachedPath,
                    fileName = fileName,
                    savedToDownloads = (downloadStates[itemId] as? AuroraDownloadState.Ready)?.savedToDownloads ?: false,
                )
                updateItemDownloadState(itemId, readyState)
                if (autoSaveToDownloads) {
                    performSaveToDownloads(itemId, cachedPath, fileName)
                }
                if (autoInstall) {
                    val _ = _events.tryEmit(AuroraCatalogEvent.LaunchInstaller(cachedPath, format))
                }
                return@launch
            }

            try {
                catalogRepository.downloadPackage(
                    downloadUrl = downloadUrl,
                    fileName = fileName,
                    expectedSha256 = sha256,
                ).collect { downloadState ->
                    updateItemDownloadState(itemId, downloadState)
                    if (downloadState is AuroraDownloadState.Ready) {
                        if (autoSaveToDownloads) {
                            performSaveToDownloads(itemId, downloadState.filePath, downloadState.fileName)
                        }
                        if (autoInstall) {
                            val _ = _events.tryEmit(AuroraCatalogEvent.LaunchInstaller(downloadState.filePath, format))
                        }
                    }
                }
            } catch (e: CancellationException) {
                updateItemDownloadState(itemId, AuroraDownloadState.Idle)
                throw e
            } finally {
                val _ = activeDownloadJobs.remove(itemId)
            }
        }
    }

    private fun cancelDownload(itemId: String) {
        activeDownloadJobs.remove(itemId)?.cancel()
        updateItemDownloadState(itemId, AuroraDownloadState.Idle)
    }

    private fun saveReadyFile(itemId: String, filePath: String, fileName: String) {
        viewModelScope.launch {
            performSaveToDownloads(itemId, filePath, fileName)
        }
    }

    private suspend fun performSaveToDownloads(itemId: String, filePath: String, fileName: String) {
        val result = catalogRepository.saveToPublicDownloads(filePath, fileName)
        result.fold(
            onSuccess = { savedLocation ->
                updateItemDownloadState(
                    itemId,
                    AuroraDownloadState.Ready(
                        filePath = filePath,
                        fileName = fileName,
                        savedToDownloads = true,
                    ),
                )
                val _ = _events.tryEmit(
                    AuroraCatalogEvent.ShowMessage(
                        messageResId = R.string.aurora_catalog_saved_to_downloads,
                        arg = savedLocation,
                    ),
                )
            },
            onFailure = {
                val _ = _events.tryEmit(
                    AuroraCatalogEvent.ShowMessage(
                        messageResId = R.string.aurora_catalog_save_failed,
                    ),
                )
            },
        )
    }

    private fun updateItemDownloadState(itemId: String, downloadState: AuroraDownloadState) {
        downloadStates[itemId] = downloadState
        _state.update { current ->
            val updatedModule = current.moduleItem?.let { module ->
                if (module.entry.id == itemId) module.copy(downloadState = downloadState) else module
            }
            val updatedTargets = current.targetItems.map { target ->
                if (target.entry.id == itemId) target.copy(downloadState = downloadState) else target
            }
            val updatedRootModules = current.rootModuleItems.map { rootMod ->
                if (rootMod.entry.id == itemId) rootMod.copy(downloadState = downloadState) else rootMod
            }
            current.copy(
                moduleItem = updatedModule,
                targetItems = updatedTargets,
                rootModuleItems = updatedRootModules,
            )
        }
    }

    override fun onCleared() {
        fetchJob?.cancel()
        activeDownloadJobs.values.forEach { it.cancel() }
        activeDownloadJobs.clear()
        super.onCleared()
    }

    private data class Quadruple<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
    )
}
