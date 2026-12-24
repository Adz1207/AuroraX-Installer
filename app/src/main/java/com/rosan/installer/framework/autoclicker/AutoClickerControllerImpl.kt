// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025 Kevin Buzeau (Smart-AutoClicker / Klick'r - GPLv3 click-loop concepts)
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.framework.autoclicker

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.rosan.installer.domain.autoclicker.AutoClickerController
import com.rosan.installer.domain.autoclicker.AutoClickerDefaults
import com.rosan.installer.domain.autoclicker.AutoClickerError
import com.rosan.installer.domain.autoclicker.AutoClickerScript
import com.rosan.installer.domain.autoclicker.AutoClickerScriptRepository
import com.rosan.installer.domain.autoclicker.AutoClickerScriptStore
import com.rosan.installer.domain.autoclicker.AutoClickerState
import com.rosan.installer.domain.autoclicker.AutoClickerTargetApp
import com.rosan.installer.domain.autoclicker.AutoClickerTargetType
import com.rosan.installer.domain.autoclicker.ClickPoint
import com.rosan.installer.domain.autoclicker.applyCoordinateJitter
import com.rosan.installer.domain.autoclicker.buildDefaultScriptName
import com.rosan.installer.domain.autoclicker.nextPointIndex
import com.rosan.installer.domain.autoclicker.sanitizeIntervalMs
import com.rosan.installer.domain.autoclicker.sanitizeMaxClicks
import com.rosan.installer.domain.autoclicker.sanitizeSwipeDurationMs
import com.rosan.installer.domain.autoclicker.shouldContinueClicking
import com.rosan.installer.domain.autoclicker.togglePointType
import com.rosan.installer.domain.autoclicker.upsertAutoClickerScript
import com.rosan.installer.domain.settings.provider.SystemAppProvider
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

internal fun getRealDisplaySize(context: Context): Pair<Int, Int> {
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    if (wm != null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        } else {
            val realMetrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay?.getRealMetrics(realMetrics)
            if (realMetrics.widthPixels > 0 && realMetrics.heightPixels > 0) {
                return realMetrics.widthPixels to realMetrics.heightPixels
            }
        }
    }
    val fallback = context.resources.displayMetrics
    return fallback.widthPixels to fallback.heightPixels
}

class AutoClickerControllerImpl(
    private val context: Context,
    private val appScope: CoroutineScope,
    private val scriptRepository: AutoClickerScriptRepository,
    private val systemAppProvider: SystemAppProvider,
) : AutoClickerController {
    private val executor = RootTouchExecutor()
    private val mutableState = MutableStateFlow(
        AutoClickerState(
            hasOverlayPermission = Settings.canDrawOverlays(context),
        ),
    )
    override val state: StateFlow<AutoClickerState> = mutableState.asStateFlow()

    private var clickJob: Job? = null

    init {
        val _ = appScope.launch(Dispatchers.IO) {
            val store = scriptRepository.loadStore()
            val lastScript = store.lastLoadedScriptId?.let { id ->
                store.scripts.firstOrNull { it.id == id }
            }
            mutableState.update { current ->
                if (lastScript != null && current.config.points.isEmpty() && !current.isOverlayActive) {
                    current.copy(
                        savedScripts = store.scripts,
                        activeScriptId = lastScript.id,
                        config = lastScript.config,
                        selectedApp = lastScript.targetApp ?: current.selectedApp,
                    )
                } else {
                    current.copy(savedScripts = store.scripts)
                }
            }
        }
    }

    override suspend fun refreshEnvironment(probeRoot: Boolean) {
        val canDraw = Settings.canDrawOverlays(context)
        mutableState.update {
            val cleared = canDraw && it.lastError == AutoClickerError.OVERLAY_PERMISSION_DENIED
            it.copy(
                hasOverlayPermission = canDraw,
                lastError = if (cleared) null else it.lastError,
                lastErrorDetail = if (cleared) null else it.lastErrorDetail,
            )
        }
        if (probeRoot) {
            val rootOk = executor.probeRoot()
            mutableState.update {
                val cleared = rootOk && it.lastError == AutoClickerError.ROOT_PERMISSION_DENIED
                it.copy(
                    isRootAvailable = rootOk,
                    lastError = if (cleared) null else it.lastError,
                    lastErrorDetail = if (cleared) null else it.lastErrorDetail,
                )
            }
        }
    }

    override fun updateInterval(intervalMs: Long) {
        val sanitized = sanitizeIntervalMs(intervalMs)
        mutableState.update {
            it.copy(config = it.config.copy(intervalMs = sanitized))
        }
    }

    override fun updateSwipeDuration(durationMs: Long) {
        val sanitized = sanitizeSwipeDurationMs(durationMs)
        mutableState.update {
            it.copy(config = it.config.copy(swipeDurationMs = sanitized))
        }
    }

    override fun setInitialTargetType(type: AutoClickerTargetType) {
        val (_, screenHeight) = getRealDisplaySize(context)
        val defaultSwipeOffset = (screenHeight * 0.24f).toInt().coerceAtLeast(160)
        mutableState.update { current ->
            val updatedPoints = if (!current.isRunning && current.config.points.size == 1) {
                val first = current.config.points.first()
                if (first.type != type) {
                    listOf(
                        togglePointType(
                            point = first,
                            screenHeight = screenHeight,
                            defaultSwipeOffsetPx = defaultSwipeOffset,
                        ),
                    )
                } else {
                    current.config.points
                }
            } else {
                current.config.points
            }
            current.copy(
                config = current.config.copy(
                    initialTargetType = type,
                    points = updatedPoints,
                ),
            )
        }
    }

    override fun setJitterEnabled(enabled: Boolean) {
        mutableState.update {
            it.copy(config = it.config.copy(jitterEnabled = enabled))
        }
    }

    override fun updateMaxClicks(maxClicks: Int) {
        val sanitized = sanitizeMaxClicks(maxClicks)
        mutableState.update {
            it.copy(config = it.config.copy(maxClicks = sanitized))
        }
    }

    override fun setPoints(points: List<ClickPoint>) {
        mutableState.update {
            it.copy(config = it.config.copy(points = points.take(AutoClickerDefaults.MAX_POINTS)))
        }
    }

    override fun addPoint(x: Int, y: Int) {
        mutableState.update { current ->
            if (current.isRunning || current.config.points.size >= AutoClickerDefaults.MAX_POINTS) {
                return@update current
            }
            val nextId = (current.config.points.maxOfOrNull { it.id } ?: 0) + 1
            val updated = current.config.points + ClickPoint(
                id = nextId,
                x = x,
                y = y,
                type = AutoClickerTargetType.TAP,
            )
            current.copy(config = current.config.copy(points = updated))
        }
    }

    override fun addSwipePoint(startX: Int, startY: Int, endX: Int, endY: Int) {
        mutableState.update { current ->
            if (current.isRunning || current.config.points.size >= AutoClickerDefaults.MAX_POINTS) {
                return@update current
            }
            val nextId = (current.config.points.maxOfOrNull { it.id } ?: 0) + 1
            val updated = current.config.points + ClickPoint(
                id = nextId,
                x = startX,
                y = startY,
                type = AutoClickerTargetType.SWIPE,
                endX = endX,
                endY = endY,
            )
            current.copy(config = current.config.copy(points = updated))
        }
    }

    override fun togglePointType(id: Int) {
        val (_, screenHeight) = getRealDisplaySize(context)
        val defaultSwipeOffset = (screenHeight * 0.24f).toInt().coerceAtLeast(160)
        mutableState.update { current ->
            if (current.isRunning) return@update current
            val updated = current.config.points.map { point ->
                if (point.id == id) {
                    togglePointType(
                        point = point,
                        screenHeight = screenHeight,
                        defaultSwipeOffsetPx = defaultSwipeOffset,
                    )
                } else {
                    point
                }
            }
            val firstType = updated.firstOrNull()?.type ?: current.config.initialTargetType
            current.copy(
                config = current.config.copy(
                    initialTargetType = if (updated.size == 1) firstType else current.config.initialTargetType,
                    points = updated,
                ),
            )
        }
    }

    override fun removeLastPoint() {
        mutableState.update { current ->
            if (current.isRunning || current.config.points.size <= 1) {
                return@update current
            }
            current.copy(config = current.config.copy(points = current.config.points.dropLast(1)))
        }
    }

    override fun updatePointPosition(id: Int, x: Int, y: Int) {
        mutableState.update { current ->
            val updated = current.config.points.map { point ->
                if (point.id == id) {
                    if (point.type == AutoClickerTargetType.TAP) {
                        point.copy(x = x, y = y, endX = x, endY = y)
                    } else {
                        point.copy(x = x, y = y)
                    }
                } else {
                    point
                }
            }
            current.copy(config = current.config.copy(points = updated))
        }
    }

    override fun updatePointEndPosition(id: Int, endX: Int, endY: Int) {
        mutableState.update { current ->
            val updated = current.config.points.map { point ->
                if (point.id == id) point.copy(endX = endX, endY = endY) else point
            }
            current.copy(config = current.config.copy(points = updated))
        }
    }

    override fun startOverlay(): Boolean {
        val canDraw = Settings.canDrawOverlays(context)
        if (!canDraw) {
            mutableState.update {
                it.copy(
                    hasOverlayPermission = false,
                    lastError = AutoClickerError.OVERLAY_PERMISSION_DENIED,
                    lastErrorDetail = null,
                )
            }
            return false
        }
        mutableState.update {
            it.copy(
                hasOverlayPermission = true,
                lastError = null,
                lastErrorDetail = null,
            )
        }
        val intent = Intent(context, AutoClickerOverlayService::class.java).apply {
            action = AutoClickerOverlayService.ACTION_START_OVERLAY
        }
        ContextCompat.startForegroundService(context, intent)
        return true
    }

    override fun stopOverlay() {
        stopClicking()
        val intent = Intent(context, AutoClickerOverlayService::class.java).apply {
            action = AutoClickerOverlayService.ACTION_STOP_OVERLAY
        }
        val _ = context.stopService(intent)
        onOverlayStopped()
    }

    override fun startClicking() {
        if (clickJob?.isActive == true) return
        val current = mutableState.value
        if (current.config.points.isEmpty()) {
            mutableState.update {
                it.copy(
                    lastError = AutoClickerError.NO_POINTS,
                    lastErrorDetail = null,
                )
            }
            return
        }

        mutableState.update {
            it.copy(
                isRunning = true,
                clickCount = 0L,
                activePointIndex = -1,
                lastError = null,
                lastErrorDetail = null,
            )
        }

        clickJob = appScope.launch(Dispatchers.IO) {
            try {
                if (!executor.openSession()) {
                    if (isActive && mutableState.value.isRunning) {
                        mutableState.update {
                            it.copy(
                                isRunning = false,
                                isRootAvailable = false,
                                activePointIndex = -1,
                                lastError = AutoClickerError.ROOT_PERMISSION_DENIED,
                                lastErrorDetail = null,
                            )
                        }
                    }
                    return@launch
                }

                mutableState.update { it.copy(isRootAvailable = true) }

                // Give WindowManager time to hide marker/connector surfaces so Android 12+ does not drop touches.
                delay(PRE_START_SETTLE_MS)

                var pointIdx = -1
                var completed = 0L

                while (isActive) {
                    val snapshot = mutableState.value
                    val config = snapshot.config
                    val points = config.points
                    if (!snapshot.isRunning || points.isEmpty()) break
                    if (!shouldContinueClicking(completed, config.maxClicks)) break

                    val (screenWidth, screenHeight) = getRealDisplaySize(context)

                    pointIdx = nextPointIndex(pointIdx, points.size)
                    val target = points[pointIdx]
                    mutableState.update { it.copy(activePointIndex = pointIdx) }

                    val tapStart = System.currentTimeMillis()
                    val result = when (target.type) {
                        AutoClickerTargetType.TAP -> {
                            val (tapX, tapY) = applyCoordinateJitter(
                                x = target.x,
                                y = target.y,
                                jitterEnabled = config.jitterEnabled,
                                jitterPx = config.jitterPx,
                                screenWidth = screenWidth,
                                screenHeight = screenHeight,
                            )
                            executor.dispatchTap(
                                x = tapX,
                                y = tapY,
                                pressDurationMs = config.pressDurationMs,
                            )
                        }

                        AutoClickerTargetType.SWIPE -> {
                            val (startX, startY) = applyCoordinateJitter(
                                x = target.x,
                                y = target.y,
                                jitterEnabled = config.jitterEnabled,
                                jitterPx = config.jitterPx,
                                screenWidth = screenWidth,
                                screenHeight = screenHeight,
                            )
                            val (endX, endY) = applyCoordinateJitter(
                                x = target.endX,
                                y = target.endY,
                                jitterEnabled = config.jitterEnabled,
                                jitterPx = config.jitterPx,
                                screenWidth = screenWidth,
                                screenHeight = screenHeight,
                            )
                            executor.dispatchSwipe(
                                startX = startX,
                                startY = startY,
                                endX = endX,
                                endY = endY,
                                durationMs = config.swipeDurationMs,
                            )
                        }
                    }
                    if (!isActive || !mutableState.value.isRunning) break
                    if (!result.success) {
                        mutableState.update {
                            it.copy(
                                isRunning = false,
                                activePointIndex = -1,
                                lastError = AutoClickerError.ROOT_SHELL_FAILED,
                                lastErrorDetail = result.errorDetail,
                            )
                        }
                        break
                    }

                    completed++
                    mutableState.update { it.copy(clickCount = completed) }

                    if (!shouldContinueClicking(completed, config.maxClicks)) break

                    val elapsed = (System.currentTimeMillis() - tapStart).coerceAtLeast(0L)
                    val remainingDelay = (config.intervalMs - elapsed).coerceAtLeast(MIN_LOOP_BREATHER_MS)
                    delay(remainingDelay)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Unexpected error in Root AutoClicker loop")
                mutableState.update {
                    it.copy(
                        lastError = AutoClickerError.ROOT_SHELL_FAILED,
                        lastErrorDetail = e.message,
                    )
                }
            } finally {
                executor.closeSession()
                mutableState.update {
                    it.copy(
                        isRunning = false,
                        activePointIndex = -1,
                    )
                }
            }
        }
    }

    override fun stopClicking() {
        val activeJob = clickJob
        clickJob = null
        mutableState.update {
            it.copy(
                isRunning = false,
                activePointIndex = -1,
            )
        }
        activeJob?.cancel()
        executor.abortSession()
        if (activeJob == null) {
            val _ = appScope.launch(Dispatchers.IO) { executor.closeSession() }
        }
    }

    override fun toggleClicking() {
        if (mutableState.value.isRunning) {
            stopClicking()
        } else {
            startClicking()
        }
    }

    override fun clearError() {
        mutableState.update { it.copy(lastError = null, lastErrorDetail = null) }
    }

    override fun selectTargetApp(app: AutoClickerTargetApp?) {
        mutableState.update { it.copy(selectedApp = app) }
    }

    override fun launchSelectedApp(): Boolean {
        val pkg = mutableState.value.selectedApp?.packageName ?: return false
        return try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return false
            context.startActivity(launchIntent)
            true
        } catch (e: Exception) {
            Timber.w(e, "Failed to launch target app: $pkg")
            false
        }
    }

    override suspend fun loadUserApps(): List<AutoClickerTargetApp> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPkg = context.packageName
        systemAppProvider.getInstalledApps()
            .asSequence()
            .filter { app ->
                !app.isSystemApp &&
                    app.packageName != selfPkg &&
                    pm.getLaunchIntentForPackage(app.packageName) != null
            }
            .map { app ->
                AutoClickerTargetApp(
                    packageName = app.packageName,
                    label = app.label?.takeIf { it.isNotBlank() } ?: app.packageName,
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    override fun saveCurrentScript(name: String): AutoClickerScript? {
        val current = mutableState.value
        val effectivePoints = if (current.config.points.isNotEmpty()) {
            current.config.points
        } else {
            val (screenWidth, screenHeight) = getRealDisplaySize(context)
            val cx = (screenWidth / 2).coerceAtLeast(1)
            if (current.config.initialTargetType == AutoClickerTargetType.SWIPE) {
                val startY = (screenHeight * 0.62f).roundToInt().coerceAtLeast(1)
                val endY = (screenHeight * 0.34f).roundToInt().coerceAtLeast(1)
                listOf(
                    ClickPoint(
                        id = 1,
                        x = cx,
                        y = startY,
                        type = AutoClickerTargetType.SWIPE,
                        endX = cx,
                        endY = endY,
                    ),
                )
            } else {
                listOf(
                    ClickPoint(
                        id = 1,
                        x = cx,
                        y = (screenHeight / 2).coerceAtLeast(1),
                        type = AutoClickerTargetType.TAP,
                    ),
                )
            }
        }
        val effectiveConfig = current.config.copy(points = effectivePoints)
        val (updatedScripts, saved) = upsertAutoClickerScript(
            existingScripts = current.savedScripts,
            name = name,
            targetApp = current.selectedApp,
            config = effectiveConfig,
            newId = UUID.randomUUID().toString(),
            nowMillis = System.currentTimeMillis(),
        )
        mutableState.update {
            it.copy(
                config = effectiveConfig,
                savedScripts = updatedScripts,
                activeScriptId = saved.id,
            )
        }
        persistStoreAsync(AutoClickerScriptStore(scripts = updatedScripts, lastLoadedScriptId = saved.id))
        return saved
    }

    override fun quickSaveCurrentScript(): AutoClickerScript? {
        val current = mutableState.value
        val suggestedName = current.activeScript?.name
            ?: buildDefaultScriptName(current.selectedApp?.label, current.savedScripts.size + 1)
        return saveCurrentScript(suggestedName)
    }

    override fun loadScript(scriptId: String): Boolean {
        val current = mutableState.value
        val targetScript = current.savedScripts.firstOrNull { it.id == scriptId } ?: return false
        if (current.isRunning) {
            stopClicking()
        }
        mutableState.update { state ->
            state.copy(
                config = targetScript.config,
                activeScriptId = targetScript.id,
                selectedApp = targetScript.targetApp ?: state.selectedApp,
                clickCount = 0L,
                activePointIndex = -1,
                lastError = null,
                lastErrorDetail = null,
            )
        }
        persistStoreAsync(
            AutoClickerScriptStore(
                scripts = mutableState.value.savedScripts,
                lastLoadedScriptId = targetScript.id,
            ),
        )
        return true
    }

    override fun deleteScript(scriptId: String) {
        val updated = mutableState.value.savedScripts.filterNot { it.id == scriptId }
        val nextActiveId = mutableState.value.activeScriptId?.takeIf { it != scriptId }
        mutableState.update {
            it.copy(
                savedScripts = updated,
                activeScriptId = nextActiveId,
            )
        }
        persistStoreAsync(AutoClickerScriptStore(scripts = updated, lastLoadedScriptId = nextActiveId))
    }

    private fun persistStoreAsync(store: AutoClickerScriptStore) {
        val _ = appScope.launch(Dispatchers.IO) {
            scriptRepository.saveStore(store)
        }
    }

    internal fun onOverlayStarted() {
        mutableState.update {
            it.copy(
                isOverlayActive = true,
                hasOverlayPermission = true,
            )
        }
    }

    internal fun onOverlayStopped() {
        val activeJob = clickJob
        clickJob = null
        mutableState.update {
            it.copy(
                isOverlayActive = false,
                isRunning = false,
                activePointIndex = -1,
            )
        }
        activeJob?.cancel()
        executor.abortSession()
        if (activeJob == null) {
            val _ = appScope.launch(Dispatchers.IO) { executor.closeSession() }
        }
    }

    companion object {
        private const val PRE_START_SETTLE_MS = 180L
        private const val MIN_LOOP_BREATHER_MS = 15L
    }
}
