// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.domain.autoclicker

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoClickerDomainTest {
    @Test
    fun sanitizeIntervalMsClampsToSafeBounds() {
        assertEquals(AutoClickerDefaults.MIN_INTERVAL_MS, sanitizeIntervalMs(0L))
        assertEquals(AutoClickerDefaults.MIN_INTERVAL_MS, sanitizeIntervalMs(10L))
        assertEquals(350L, sanitizeIntervalMs(350L))
        assertEquals(AutoClickerDefaults.MAX_INTERVAL_MS, sanitizeIntervalMs(120_000L))
    }

    @Test
    fun speedPresetMatchesStandardIntervals() {
        assertEquals(AutoClickerSpeedPreset.FAST, AutoClickerSpeedPreset.fromInterval(150L))
        assertEquals(AutoClickerSpeedPreset.NORMAL, AutoClickerSpeedPreset.fromInterval(350L))
        assertEquals(AutoClickerSpeedPreset.SLOW, AutoClickerSpeedPreset.fromInterval(1000L))
        assertEquals(AutoClickerSpeedPreset.CUSTOM, AutoClickerSpeedPreset.fromInterval(450L))
    }

    @Test
    fun shouldContinueClickingHonorsUnlimitedAndFiniteLimits() {
        assertTrue(shouldContinueClicking(completedClicks = 9999L, maxClicks = 0))
        assertTrue(shouldContinueClicking(completedClicks = 49L, maxClicks = 50))
        assertFalse(shouldContinueClicking(completedClicks = 50L, maxClicks = 50))
    }

    @Test
    fun nextPointIndexCyclesThroughTargets() {
        assertEquals(-1, nextPointIndex(currentIndex = -1, pointCount = 0))
        assertEquals(0, nextPointIndex(currentIndex = -1, pointCount = 3))
        assertEquals(1, nextPointIndex(currentIndex = 0, pointCount = 3))
        assertEquals(2, nextPointIndex(currentIndex = 1, pointCount = 3))
        assertEquals(0, nextPointIndex(currentIndex = 2, pointCount = 3))
    }

    @Test
    fun applyCoordinateJitterStaysWithinScreenAndRadius() {
        val random = Random(42)
        repeat(50) {
            val (x, y) = applyCoordinateJitter(
                x = 2,
                y = 1919,
                jitterEnabled = true,
                jitterPx = 6,
                screenWidth = 1080,
                screenHeight = 1920,
                random = random,
            )
            assertTrue(x in 0..8)
            assertTrue(y in 1913..1919)
        }

        val (exactX, exactY) = applyCoordinateJitter(
            x = 500,
            y = 900,
            jitterEnabled = false,
            jitterPx = 10,
            screenWidth = 1080,
            screenHeight = 1920,
        )
        assertEquals(500 to 900, exactX to exactY)
    }

    @Test
    fun buildRootTouchCommandFormatsTapAndLongPressSafely() {
        assertEquals("/system/bin/input tap 540 960", buildRootTouchCommand(540, 960, 35L))
        assertEquals("/system/bin/input tap 0 0", buildRootTouchCommand(-5, -10, 35L))
        assertEquals(
            "/system/bin/input swipe 300 400 300 400 180",
            buildRootTouchCommand(300, 400, 180L),
        )
    }

    @Test
    fun swipeDurationSanitizationPresetsAndRootSwipeCommand() {
        assertEquals(AutoClickerDefaults.MIN_SWIPE_DURATION_MS, sanitizeSwipeDurationMs(10L))
        assertEquals(300L, sanitizeSwipeDurationMs(300L))
        assertEquals(AutoClickerDefaults.MAX_SWIPE_DURATION_MS, sanitizeSwipeDurationMs(9999L))

        assertEquals(AutoClickerSwipePreset.FAST, AutoClickerSwipePreset.fromDuration(150L))
        assertEquals(AutoClickerSwipePreset.NORMAL, AutoClickerSwipePreset.fromDuration(300L))
        assertEquals(AutoClickerSwipePreset.SLOW, AutoClickerSwipePreset.fromDuration(600L))
        assertEquals(AutoClickerSwipePreset.CUSTOM, AutoClickerSwipePreset.fromDuration(450L))

        assertEquals(
            "/system/bin/input swipe 500 1400 500 600 300",
            buildRootSwipeCommand(500, 1400, 500, 600, 300L),
        )
        assertEquals(
            "/system/bin/input swipe 0 0 100 200 80",
            buildRootSwipeCommand(-20, -10, 100, 200, 10L),
        )
    }

    @Test
    fun togglePointTypeSwitchesBetweenTapAndSwipeWithinBounds() {
        val tapCenter = ClickPoint(id = 1, x = 540, y = 1000, type = AutoClickerTargetType.TAP)
        val swipeUp = togglePointType(tapCenter, screenHeight = 2400, defaultSwipeOffsetPx = 400)
        assertEquals(AutoClickerTargetType.SWIPE, swipeUp.type)
        assertEquals(540, swipeUp.endX)
        assertEquals(600, swipeUp.endY)

        val reverted = togglePointType(swipeUp, screenHeight = 2400, defaultSwipeOffsetPx = 400)
        assertEquals(AutoClickerTargetType.TAP, reverted.type)
        assertEquals(540, reverted.endX)
        assertEquals(1000, reverted.endY)

        val tapNearTop = ClickPoint(id = 1, x = 540, y = 120, type = AutoClickerTargetType.TAP)
        val swipeDown = togglePointType(tapNearTop, screenHeight = 2400, defaultSwipeOffsetPx = 400)
        assertEquals(AutoClickerTargetType.SWIPE, swipeDown.type)
        assertEquals(520, swipeDown.endY)
    }

    @Test
    fun upsertScriptCreatesUpdatesAndSerializesStore() {
        val targetApp = AutoClickerTargetApp(packageName = "com.example.demo", label = "Demo App")
        val config = AutoClickerConfig(
            intervalMs = 250L,
            swipeDurationMs = 400L,
            points = listOf(
                ClickPoint(id = 1, x = 300, y = 900, type = AutoClickerTargetType.TAP),
                ClickPoint(id = 2, x = 540, y = 1600, type = AutoClickerTargetType.SWIPE, endX = 540, endY = 600),
            ),
        )

        assertEquals("Demo App #1", buildDefaultScriptName("Demo App", 1))
        assertEquals("Script #2", buildDefaultScriptName(null, 2))

        val (firstList, saved1) = upsertAutoClickerScript(
            existingScripts = emptyList(),
            name = "My Script",
            targetApp = targetApp,
            config = config,
            newId = "id-1",
            nowMillis = 1000L,
        )
        assertEquals(1, firstList.size)
        assertEquals("id-1", saved1.id)
        assertEquals("My Script", saved1.name)

        // Updating with the same name (case-insensitive) preserves the existing ID and updates config.
        val updatedConfig = config.copy(intervalMs = 500L)
        val (secondList, saved2) = upsertAutoClickerScript(
            existingScripts = firstList,
            name = "my script",
            targetApp = targetApp,
            config = updatedConfig,
            newId = "id-2",
            nowMillis = 2000L,
        )
        assertEquals(1, secondList.size)
        assertEquals("id-1", saved2.id)
        assertEquals(500L, saved2.config.intervalMs)

        val store = AutoClickerScriptStore(scripts = secondList, lastLoadedScriptId = saved2.id)
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val encoded = json.encodeToString(AutoClickerScriptStore.serializer(), store)
        val decoded = json.decodeFromString(AutoClickerScriptStore.serializer(), encoded)
        assertEquals(store, decoded)
    }
}
