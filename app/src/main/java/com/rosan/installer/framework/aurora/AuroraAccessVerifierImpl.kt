// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.framework.aurora

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import com.rosan.installer.domain.aurora.AuroraAccessConfig
import com.rosan.installer.domain.aurora.AuroraAccessSnapshot
import com.rosan.installer.domain.aurora.AuroraAccessState
import com.rosan.installer.domain.aurora.AuroraAccessVerifier
import com.rosan.installer.domain.aurora.evaluateAuroraAccess
import com.rosan.installer.framework.privileged.core.infrastructure.process.SHELL_ROOT
import com.rosan.installer.framework.privileged.core.infrastructure.process.SU_ARGS
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

class AuroraAccessVerifierImpl(private val context: Context) : AuroraAccessVerifier {
    private val mutableState = MutableStateFlow<AuroraAccessState>(AuroraAccessState.Checking)
    override val accessState: StateFlow<AuroraAccessState> = mutableState.asStateFlow()

    private val verifyMutex = Mutex()
    private var lastVerifiedElapsedMs: Long = 0L

    override suspend fun verify(force: Boolean): AuroraAccessState = withContext(Dispatchers.IO) {
        verifyMutex.withLock {
            val current = mutableState.value
            val now = SystemClock.elapsedRealtime()
            if (!force && current is AuroraAccessState.Authorized && (now - lastVerifiedElapsedMs) < CACHE_TTL_MS) {
                // Fast live re-check of com.aurora.maps via PackageManager without extra su prompts
                val (pkgInstalled, pkgEnabled) = checkAuroraPackageViaPm()
                if (pkgInstalled && pkgEnabled) {
                    return@withLock current
                }
            }

            mutableState.value = AuroraAccessState.Checking
            val snapshot = probeDeviceStatus()
            val result = evaluateAuroraAccess(snapshot)
            if (result is AuroraAccessState.Authorized) {
                lastVerifiedElapsedMs = SystemClock.elapsedRealtime()
            }
            mutableState.value = result
            result
        }
    }

    private fun probeDeviceStatus(): AuroraAccessSnapshot {
        val (pmInstalled, pmEnabled) = checkAuroraPackageViaPm()

        // First try direct filesystem check (works on permissive/privileged environments)
        val directModules = checkRootModulesDirectly()
        if (directModules.isNotEmpty() && pmInstalled) {
            return AuroraAccessSnapshot(
                activeRootModules = directModules,
                isAuroraPackageInstalled = pmInstalled,
                isAuroraPackageEnabled = pmEnabled,
                rootAccessGranted = true,
            )
        }

        // Probe via root shell (single su invocation checks both /data/adb/modules and pm fallback)
        val rootProbe = runRootProbe()
        val activeModules = (directModules + rootProbe.activeModules).distinct()
        val finalInstalled = pmInstalled || rootProbe.pkgInstalled
        val finalEnabled = if (pmInstalled) pmEnabled else rootProbe.pkgEnabled

        return AuroraAccessSnapshot(
            activeRootModules = activeModules,
            isAuroraPackageInstalled = finalInstalled,
            isAuroraPackageEnabled = finalEnabled,
            rootAccessGranted = rootProbe.rootGranted || directModules.isNotEmpty(),
        )
    }

    private fun checkAuroraPackageViaPm(): Pair<Boolean, Boolean> = try {
        val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getApplicationInfo(
                AuroraAccessConfig.REQUIRED_AURORA_PACKAGE,
                PackageManager.ApplicationInfoFlags.of(0),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(AuroraAccessConfig.REQUIRED_AURORA_PACKAGE, 0)
        }
        true to appInfo.enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false to false
    } catch (e: Exception) {
        Timber.w(e, "Failed to query ${AuroraAccessConfig.REQUIRED_AURORA_PACKAGE} via PackageManager")
        false to false
    }

    private fun checkRootModulesDirectly(): List<String> = AuroraAccessConfig.REQUIRED_ROOT_MODULES.filter { moduleId ->
        val dir = File("/data/adb/modules/$moduleId")
        val prop = File(dir, "module.prop")
        val disable = File(dir, "disable")
        val remove = File(dir, "remove")
        runCatching {
            dir.isDirectory && prop.isFile && !disable.exists() && !remove.exists()
        }.getOrDefault(false)
    }

    internal data class RootProbeResult(
        val rootGranted: Boolean,
        val activeModules: List<String>,
        val pkgInstalled: Boolean,
        val pkgEnabled: Boolean,
    )

    private fun runRootProbe(): RootProbeResult {
        val script = buildRootProbeScript()
        val invocations = listOf(
            listOf(SHELL_ROOT, SU_ARGS, "-c", script),
            listOf(SHELL_ROOT, "-c", script),
        )
        for (cmd in invocations) {
            val output = executeWithTimeout(cmd) ?: continue
            val parsed = parseRootProbeOutput(output)
            if (parsed.rootGranted) return parsed
        }
        return RootProbeResult(
            rootGranted = false,
            activeModules = emptyList(),
            pkgInstalled = false,
            pkgEnabled = false,
        )
    }

    private fun executeWithTimeout(command: List<String>): String? = try {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .start()
        val finished = process.waitFor(SU_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            Timber.w("Root probe timed out for command: ${command.firstOrNull()}")
            null
        } else {
            process.inputStream.bufferedReader().use { it.readText() }
        }
    } catch (e: Exception) {
        Timber.d(e, "Root probe invocation failed: ${command.firstOrNull()}")
        null
    }

    internal companion object {
        private const val CACHE_TTL_MS = 60_000L
        private const val SU_TIMEOUT_SECONDS = 5L
        private const val MARKER_ROOT_OK = "AURORA_ROOT_OK"
        private const val PREFIX_MOD = "AURORA_MOD:"
        private const val PKG_ENABLED = "AURORA_PKG:ENABLED"
        private const val PKG_DISABLED = "AURORA_PKG:DISABLED"

        fun buildRootProbeScript(): String {
            val modules = AuroraAccessConfig.REQUIRED_ROOT_MODULES.joinToString(" ")
            val pkg = AuroraAccessConfig.REQUIRED_AURORA_PACKAGE
            return """
                echo "$MARKER_ROOT_OK"
                for m in $modules; do
                  d="/data/adb/modules/${'$'}m"
                  if [ -d "${'$'}d" ] && [ -f "${'$'}d/module.prop" ] && [ ! -e "${'$'}d/disable" ] && [ ! -e "${'$'}d/remove" ]; then
                    echo "$PREFIX_MOD${'$'}m"
                  fi
                done
                if pm list packages -e "$pkg" 2>/dev/null | grep -qx "package:$pkg"; then
                  echo "$PKG_ENABLED"
                elif pm list packages -d "$pkg" 2>/dev/null | grep -qx "package:$pkg"; then
                  echo "$PKG_DISABLED"
                fi
            """.trimIndent()
        }

        internal fun parseRootProbeOutput(rawOutput: String): RootProbeResult {
            val lines = rawOutput.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val rootGranted = lines.any { it == MARKER_ROOT_OK }
            val activeModules = lines
                .filter { it.startsWith(PREFIX_MOD) }
                .map { it.removePrefix(PREFIX_MOD).trim() }
                .filter { it in AuroraAccessConfig.REQUIRED_ROOT_MODULES }
                .distinct()
            val pkgEnabled = lines.any { it == PKG_ENABLED }
            val pkgDisabled = lines.any { it == PKG_DISABLED }
            return RootProbeResult(
                rootGranted = rootGranted,
                activeModules = activeModules,
                pkgInstalled = pkgEnabled || pkgDisabled,
                pkgEnabled = pkgEnabled,
            )
        }
    }
}
