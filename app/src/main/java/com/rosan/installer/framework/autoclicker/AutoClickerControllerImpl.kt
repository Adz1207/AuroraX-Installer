// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025 Kevin Buzeau (Smart-AutoClicker / Klick'r - GPLv3 click-loop concepts)
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.framework.autoclicker

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.rosan.installer.domain.autoclicker.AutoClickerController
import com.rosan.installer.domain.autoclicker.AutoClickerDefaults
import com.rosan.installer.domain.autoclicker.AutoClickerError
import com.rosan.installer.domain.autoclicker.AutoClickerState
import com.rosan.installer.domain.autoclicker.AutoClickerTargetType
import com.rosan.installer.domain.autoclicker.ClickPoint
import com.rosan.installer.domain.autoclicker.applyCoordinateJitter
import com.rosan.installer.domain.autoclicker.nextPointIndex
import com.rosan.installer.domain.autoclicker.sanitizeIntervalMs
import com.rosan.installer.domain.autoclicker.sanitizeMaxClicks
import com.rosan.installer.domain.autoclicker.sanitizeSwipeDurationMs
import com.rosan.installer.domain.autoclicker.shouldContinueClicking
import com.rosan.installer.domain.autoclicker.togglePointType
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
import timber.log.Timber

class AutoClickerControllerImpl(
    private val context: Context,
    private val appScope: CoroutineScope,
) : AutoClickerController {
    private val executor = RootTouchExecutor()
    private val mutableState = MutableStateFlow(
        AutoClickerState(
            hasOverlayPermission = Settings.canDrawOverlays(context),
        ),
    )
    override val state: StateFlow<AutoClickerState> = mutableState.asStateFlow()

    private var clickJob: Job? = null

    override suspend fun refreshEnvironment(probeRoot: Boolean) {
        val canDraw = Settings.canDrawOverlays(context)
        mutableState.update {
            it.copy(
                hasOverlayPermission = canDraw,
                lastError = if (canDraw && it.lastError == AutoClickerError.OVERLAY_PERMISSION_DENIED) {
                    null
                } else {
                    it.lastError
                },
            )
        }
        if (probeRoot) {
            val rootOk = executor.probeRoot()
            mutableState.update {
                it.copy(
                    isRootAvailable = rootOk,
                    lastError = if (rootOk && it.lastError == AutoClickerError.ROOT_PERMISSION_DENIED) {
                        null
                    } else {
                        it.lastError
                    },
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
        val metrics = context.resources.displayMetrics
        val defaultSwipeOffset = (metrics.heightPixels * 0.24f).toInt().coerceAtLeast(160)
        mutableState.update { current ->
            val updatedPoints = if (!current.isRunning && current.config.points.size == 1) {
                val first = current.config.points.first()
                if (first.type != type) {
                    listOf(
                        togglePointType(
                            point = first,
                            screenHeight = metrics.heightPixels,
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
        val metrics = context.resources.displayMetrics
        val defaultSwipeOffset = (metrics.heightPixels * 0.24f).toInt().coerceAtLeast(160)
        mutableState.update { current ->
            if (current.isRunning) return@update current
            val updated = current.config.points.map { point ->
                if (point.id == id) {
                    togglePointType(
                        point = point,
                        screenHeight = metrics.heightPixels,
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
                )
            }
            return false
        }
        mutableState.update {
            it.copy(
                hasOverlayPermission = true,
                lastError = null,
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
            mutableState.update { it.copy(lastError = AutoClickerError.NO_POINTS) }
            return
        }

        mutableState.update {
            it.copy(
                isRunning = true,
                clickCount = 0L,
                activePointIndex = -1,
                lastError = null,
            )
        }

        clickJob = appScope.launch(Dispatchers.IO) {
            try {
                if (!executor.openSession()) {
                    mutableState.update {
                        it.copy(
                            isRunning = false,
                            isRootAvailable = false,
                            activePointIndex = -1,
                            lastError = AutoClickerError.ROOT_PERMISSION_DENIED,
                        )
                    }
                    return@launch
                }

                mutableState.update { it.copy(isRootAvailable = true) }

                // Give the overlay window a short moment to apply FLAG_NOT_TOUCHABLE before the first tap.
                delay(PRE_START_SETTLE_MS)

                var pointIdx = -1
                var completed = 0L
                val metrics = context.resources.displayMetrics
                val screenWidth = metrics.widthPixels
                val screenHeight = metrics.heightPixels

                while (isActive) {
                    val snapshot = mutableState.value
                    val config = snapshot.config
                    val points = config.points
                    if (!snapshot.isRunning || points.isEmpty()) break
                    if (!shouldContinueClicking(completed, config.maxClicks)) break

                    pointIdx = nextPointIndex(pointIdx, points.size)
                    val target = points[pointIdx]
                    mutableState.update { it.copy(activePointIndex = pointIdx) }

                    val tapStart = System.currentTimeMillis()
                    val dispatched = when (target.type) {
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
                    if (!dispatched) {
                        mutableState.update {
                            it.copy(
                                isRunning = false,
                                activePointIndex = -1,
                                lastError = AutoClickerError.ROOT_SHELL_FAILED,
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
                    it.copy(lastError = AutoClickerError.ROOT_SHELL_FAILED)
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
        clickJob?.cancel()
        clickJob = null
        executor.closeSession()
        mutableState.update {
            it.copy(
                isRunning = false,
                activePointIndex = -1,
            )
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
        mutableState.update { it.copy(lastError = null) }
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
        clickJob?.cancel()
        clickJob = null
        executor.closeSession()
        mutableState.update {
            it.copy(
                isOverlayActive = false,
                isRunning = false,
                activePointIndex = -1,
            )
        }
    }

    companion object {
        private const val PRE_START_SETTLE_MS = 120L
        private const val MIN_LOOP_BREATHER_MS = 15L
    }
}
