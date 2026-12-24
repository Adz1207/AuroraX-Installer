// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025 Kevin Buzeau (Smart-AutoClicker / Klick'r - GPLv3 click-loop concepts)
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.autoclicker

import kotlin.random.Random
import kotlinx.serialization.Serializable

object AutoClickerDefaults {
    const val MIN_INTERVAL_MS: Long = 50L
    const val MAX_INTERVAL_MS: Long = 60_000L
    const val DEFAULT_INTERVAL_MS: Long = 350L
    const val MIN_SWIPE_DURATION_MS: Long = 80L
    const val MAX_SWIPE_DURATION_MS: Long = 3_000L
    const val DEFAULT_SWIPE_DURATION_MS: Long = 300L
    const val DEFAULT_JITTER_PX: Int = 4
    const val MAX_JITTER_PX: Int = 24
    const val DEFAULT_PRESS_DURATION_MS: Long = 35L
    const val MAX_POINTS: Int = 10
    const val MAX_SAVED_SCRIPTS: Int = 30
}

enum class AutoClickerSpeedPreset(val intervalMs: Long) {
    FAST(150L),
    NORMAL(350L),
    SLOW(1000L),
    CUSTOM(-1L),
    ;

    companion object {
        fun fromInterval(intervalMs: Long): AutoClickerSpeedPreset = when (intervalMs) {
            FAST.intervalMs -> FAST
            NORMAL.intervalMs -> NORMAL
            SLOW.intervalMs -> SLOW
            else -> CUSTOM
        }
    }
}

enum class AutoClickerSwipePreset(val durationMs: Long) {
    FAST(150L),
    NORMAL(300L),
    SLOW(600L),
    CUSTOM(-1L),
    ;

    companion object {
        fun fromDuration(durationMs: Long): AutoClickerSwipePreset = when (durationMs) {
            FAST.durationMs -> FAST
            NORMAL.durationMs -> NORMAL
            SLOW.durationMs -> SLOW
            else -> CUSTOM
        }
    }
}

@Serializable
enum class AutoClickerTargetType {
    TAP,
    SWIPE,
}

@Serializable
data class ClickPoint(
    val id: Int,
    val x: Int,
    val y: Int,
    val type: AutoClickerTargetType = AutoClickerTargetType.TAP,
    val endX: Int = x,
    val endY: Int = y,
)

@Serializable
data class AutoClickerConfig(
    val intervalMs: Long = AutoClickerDefaults.DEFAULT_INTERVAL_MS,
    val swipeDurationMs: Long = AutoClickerDefaults.DEFAULT_SWIPE_DURATION_MS,
    val initialTargetType: AutoClickerTargetType = AutoClickerTargetType.TAP,
    val jitterEnabled: Boolean = true,
    val jitterPx: Int = AutoClickerDefaults.DEFAULT_JITTER_PX,
    val maxClicks: Int = 0, // 0 = unlimited
    val pressDurationMs: Long = AutoClickerDefaults.DEFAULT_PRESS_DURATION_MS,
    val points: List<ClickPoint> = emptyList(),
)

@Serializable
data class AutoClickerTargetApp(
    val packageName: String,
    val label: String,
)

@Serializable
data class AutoClickerScript(
    val id: String,
    val name: String,
    val targetApp: AutoClickerTargetApp? = null,
    val config: AutoClickerConfig = AutoClickerConfig(),
    val updatedAtMillis: Long = 0L,
)

@Serializable
data class AutoClickerScriptStore(
    val scripts: List<AutoClickerScript> = emptyList(),
    val lastLoadedScriptId: String? = null,
)

enum class AutoClickerError {
    OVERLAY_PERMISSION_DENIED,
    ROOT_PERMISSION_DENIED,
    NO_POINTS,
    ROOT_SHELL_FAILED,
}

data class AutoClickerState(
    val isOverlayActive: Boolean = false,
    val isRunning: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val isRootAvailable: Boolean? = null,
    val clickCount: Long = 0L,
    val activePointIndex: Int = -1,
    val selectedApp: AutoClickerTargetApp? = null,
    val config: AutoClickerConfig = AutoClickerConfig(),
    val savedScripts: List<AutoClickerScript> = emptyList(),
    val activeScriptId: String? = null,
    val lastError: AutoClickerError? = null,
    val lastErrorDetail: String? = null,
) {
    val speedPreset: AutoClickerSpeedPreset
        get() = AutoClickerSpeedPreset.fromInterval(config.intervalMs)

    val swipePreset: AutoClickerSwipePreset
        get() = AutoClickerSwipePreset.fromDuration(config.swipeDurationMs)

    val activeScript: AutoClickerScript?
        get() = savedScripts.firstOrNull { it.id == activeScriptId }
}

fun sanitizeIntervalMs(intervalMs: Long): Long =
    intervalMs.coerceIn(AutoClickerDefaults.MIN_INTERVAL_MS, AutoClickerDefaults.MAX_INTERVAL_MS)

fun sanitizeSwipeDurationMs(durationMs: Long): Long =
    durationMs.coerceIn(AutoClickerDefaults.MIN_SWIPE_DURATION_MS, AutoClickerDefaults.MAX_SWIPE_DURATION_MS)

fun sanitizeMaxClicks(maxClicks: Int): Int = maxClicks.coerceAtLeast(0)

fun shouldContinueClicking(completedClicks: Long, maxClicks: Int): Boolean =
    maxClicks <= 0 || completedClicks < maxClicks.toLong()

fun nextPointIndex(currentIndex: Int, pointCount: Int): Int {
    if (pointCount <= 0) return -1
    return (currentIndex + 1) % pointCount
}

fun togglePointType(
    point: ClickPoint,
    screenHeight: Int,
    defaultSwipeOffsetPx: Int,
): ClickPoint = when (point.type) {
    AutoClickerTargetType.TAP -> {
        val offset = defaultSwipeOffsetPx.coerceAtLeast(48)
        val margin = 96
        val maxY = (screenHeight - margin).coerceAtLeast(margin)
        val candidateUp = point.y - offset
        val endY = if (candidateUp >= margin) {
            candidateUp
        } else {
            (point.y + offset).coerceAtMost(maxY)
        }
        point.copy(
            type = AutoClickerTargetType.SWIPE,
            endX = point.x,
            endY = endY,
        )
    }

    AutoClickerTargetType.SWIPE -> point.copy(
        type = AutoClickerTargetType.TAP,
        endX = point.x,
        endY = point.y,
    )
}

fun applyCoordinateJitter(
    x: Int,
    y: Int,
    jitterEnabled: Boolean,
    jitterPx: Int,
    screenWidth: Int,
    screenHeight: Int,
    random: Random = Random.Default,
): Pair<Int, Int> {
    val clampedRadius = if (jitterEnabled) jitterPx.coerceIn(0, AutoClickerDefaults.MAX_JITTER_PX) else 0
    val dx = if (clampedRadius > 0) random.nextInt(-clampedRadius, clampedRadius + 1) else 0
    val dy = if (clampedRadius > 0) random.nextInt(-clampedRadius, clampedRadius + 1) else 0
    val maxX = (screenWidth - 1).coerceAtLeast(0)
    val maxY = (screenHeight - 1).coerceAtLeast(0)
    val finalX = if (maxX > 0) (x + dx).coerceIn(0, maxX) else (x + dx).coerceAtLeast(0)
    val finalY = if (maxY > 0) (y + dy).coerceIn(0, maxY) else (y + dy).coerceAtLeast(0)
    return finalX to finalY
}

fun buildRootTouchCommand(x: Int, y: Int, pressDurationMs: Long = AutoClickerDefaults.DEFAULT_PRESS_DURATION_MS): String {
    val safeX = x.coerceAtLeast(0)
    val safeY = y.coerceAtLeast(0)
    return if (pressDurationMs > 50L) {
        val safeDuration = pressDurationMs.coerceIn(51L, 5000L)
        "/system/bin/input swipe $safeX $safeY $safeX $safeY $safeDuration"
    } else {
        "/system/bin/input tap $safeX $safeY"
    }
}

fun buildRootSwipeCommand(
    startX: Int,
    startY: Int,
    endX: Int,
    endY: Int,
    durationMs: Long = AutoClickerDefaults.DEFAULT_SWIPE_DURATION_MS,
): String {
    val sx = startX.coerceAtLeast(0)
    val sy = startY.coerceAtLeast(0)
    val ex = endX.coerceAtLeast(0)
    val ey = endY.coerceAtLeast(0)
    val safeDuration = sanitizeSwipeDurationMs(durationMs)
    return "/system/bin/input swipe $sx $sy $ex $ey $safeDuration"
}

fun buildDefaultScriptName(targetAppLabel: String?, nextIndex: Int): String {
    val cleanLabel = targetAppLabel?.trim().orEmpty()
    val safeIndex = nextIndex.coerceAtLeast(1)
    return if (cleanLabel.isNotEmpty()) {
        "$cleanLabel #$safeIndex"
    } else {
        "Script #$safeIndex"
    }
}

fun upsertAutoClickerScript(
    existingScripts: List<AutoClickerScript>,
    name: String,
    targetApp: AutoClickerTargetApp?,
    config: AutoClickerConfig,
    newId: String,
    nowMillis: Long,
): Pair<List<AutoClickerScript>, AutoClickerScript> {
    val normalizedName = name.trim().ifEmpty {
        buildDefaultScriptName(targetApp?.label, existingScripts.size + 1)
    }
    val match = existingScripts.firstOrNull { it.name.equals(normalizedName, ignoreCase = true) }
    val saved = AutoClickerScript(
        id = match?.id ?: newId,
        name = normalizedName,
        targetApp = targetApp,
        config = config.copy(points = config.points.take(AutoClickerDefaults.MAX_POINTS)),
        updatedAtMillis = nowMillis,
    )
    val remaining = existingScripts.filterNot { it.id == saved.id }
    val updatedList = (listOf(saved) + remaining).take(AutoClickerDefaults.MAX_SAVED_SCRIPTS)
    return updatedList to saved
}
