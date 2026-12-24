// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.framework.autoclicker

import android.os.Build
import com.rosan.installer.domain.autoclicker.buildRootSwipeCommand
import com.rosan.installer.domain.autoclicker.buildRootTouchCommand
import com.rosan.installer.framework.privileged.core.infrastructure.process.SHELL_ROOT
import com.rosan.installer.framework.privileged.core.infrastructure.process.SU_ARGS
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

internal data class RootDispatchResult(
    val success: Boolean,
    val errorDetail: String? = null,
)

internal class RootTouchExecutor {
    private val lock = Any()
    @Volatile
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private var preferCmdInput: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    suspend fun probeRoot(): Boolean = withContext(Dispatchers.IO) {
        val candidates = listOf(
            listOf(SHELL_ROOT, "-c", "id"),
            listOf(SHELL_ROOT, SU_ARGS, "-c", "id"),
        )
        for (cmd in candidates) {
            try {
                val proc = ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .start()
                val finished = proc.waitFor(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    continue
                }
                val output = proc.inputStream.bufferedReader().use { it.readText() }
                if (proc.exitValue() == 0 && output.contains("uid=0")) {
                    return@withContext true
                }
            } catch (e: Exception) {
                Timber.d(e, "Root probe failed for ${cmd.firstOrNull()}")
            }
        }
        false
    }

    fun openSession(): Boolean = synchronized(lock) {
        if (isSessionAliveLocked()) return true
        closeSessionLocked()

        // Prefer plain `su` first so Binder/SELinux context matches interactive root shells;
        // fall back to `su -M` if needed.
        val candidates = listOf(
            listOf(SHELL_ROOT),
            listOf(SHELL_ROOT, SU_ARGS),
        )
        for (cmd in candidates) {
            try {
                val proc = ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .start()
                val out = BufferedWriter(OutputStreamWriter(proc.outputStream))
                val inp = BufferedReader(InputStreamReader(proc.inputStream))

                out.write("export PATH=/system/bin:/system/xbin:/vendor/bin:\$PATH; echo $MARKER_READY:0\n")
                out.flush()

                val probe = readUntilMarker(inp, MARKER_READY)
                if (probe.exitCode == 0) {
                    process = proc
                    writer = out
                    reader = inp
                    preferCmdInput = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    Timber.i("Opened persistent root touch session via ${cmd.joinToString(" ")}")
                    return true
                }
                proc.destroyForcibly()
            } catch (e: Exception) {
                Timber.w(e, "Failed to open root shell session via ${cmd.joinToString(" ")}")
            }
        }
        false
    }

    fun dispatchTap(x: Int, y: Int, pressDurationMs: Long): RootDispatchResult {
        val primary = buildRootTouchCommand(x = x, y = y, pressDurationMs = pressDurationMs)
        val fallback = primary.replaceFirst("/system/bin/input ", "/system/bin/cmd input ")
        return dispatchWithFallback(primary, fallback)
    }

    fun dispatchSwipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): RootDispatchResult {
        val primary = buildRootSwipeCommand(
            startX = startX,
            startY = startY,
            endX = endX,
            endY = endY,
            durationMs = durationMs,
        )
        val fallback = primary.replaceFirst("/system/bin/input ", "/system/bin/cmd input ")
        return dispatchWithFallback(primary, fallback)
    }

    private fun dispatchWithFallback(primaryCmd: String, cmdInputFallback: String): RootDispatchResult {
        val firstCmd = if (preferCmdInput) cmdInputFallback else primaryCmd
        val firstResult = dispatchCommand(firstCmd)
        if (firstResult.success) return firstResult

        val secondCmd = if (preferCmdInput) primaryCmd else cmdInputFallback
        Timber.w("Primary root touch command failed (${firstResult.errorDetail}); trying fallback: $secondCmd")
        val secondResult = dispatchCommand(secondCmd)
        if (secondResult.success) {
            preferCmdInput = !preferCmdInput
            return secondResult
        }
        return RootDispatchResult(
            success = false,
            errorDetail = secondResult.errorDetail ?: firstResult.errorDetail,
        )
    }

    private fun dispatchCommand(touchCmd: String): RootDispatchResult = synchronized(lock) {
        if (!isSessionAliveLocked() && !openSession()) {
            return RootDispatchResult(success = false, errorDetail = "Cannot open su shell")
        }
        val out = writer ?: return RootDispatchResult(success = false, errorDetail = "Root writer closed")
        val inp = reader ?: return RootDispatchResult(success = false, errorDetail = "Root reader closed")
        return try {
            out.write("$touchCmd; rc=\$?; echo $MARKER_TAP_DONE:\$rc\n")
            out.flush()
            val result = readUntilMarker(inp, MARKER_TAP_DONE)
            if (result.exitCode == null) {
                closeSessionLocked()
                return RootDispatchResult(
                    success = false,
                    errorDetail = result.output.ifBlank { "Root shell terminated unexpectedly" },
                )
            }
            if (result.exitCode != 0) {
                val detail = result.output.ifBlank { "exit=${result.exitCode}" }
                Timber.w("Root touch command exited with ${result.exitCode}: $detail ($touchCmd)")
                return RootDispatchResult(
                    success = false,
                    errorDetail = "exit=${result.exitCode}: $detail",
                )
            }
            RootDispatchResult(success = true)
        } catch (e: Exception) {
            Timber.w(e, "Root touch dispatch failed for command: $touchCmd")
            closeSessionLocked()
            RootDispatchResult(success = false, errorDetail = e.message)
        }
    }

    /**
     * Non-blocking termination safe to call from the main thread to interrupt an in-flight command.
     */
    fun abortSession() {
        try {
            process?.destroyForcibly()
        } catch (_: Exception) {
        }
    }

    fun closeSession() = synchronized(lock) {
        closeSessionLocked()
    }

    private fun isSessionAliveLocked(): Boolean {
        val proc = process ?: return false
        return proc.isAlive && writer != null && reader != null
    }

    private fun closeSessionLocked() {
        try {
            writer?.write("exit\n")
            writer?.flush()
        } catch (_: Exception) {
        }
        try {
            writer?.close()
        } catch (_: Exception) {
        }
        try {
            reader?.close()
        } catch (_: Exception) {
        }
        try {
            process?.destroy()
        } catch (_: Exception) {
        }
        writer = null
        reader = null
        process = null
    }

    private data class MarkerReadResult(
        val exitCode: Int?,
        val output: String,
    )

    private fun readUntilMarker(reader: BufferedReader, marker: String): MarkerReadResult {
        val prefix = "$marker:"
        val outputLines = mutableListOf<String>()
        var linesRead = 0
        while (linesRead < MAX_OUTPUT_LINES_PER_CMD) {
            val line = reader.readLine() ?: return MarkerReadResult(null, outputLines.joinToString("\n"))
            val trimmed = line.trim()
            if (trimmed.startsWith(prefix)) {
                val code = trimmed.removePrefix(prefix).toIntOrNull()
                return MarkerReadResult(code, outputLines.joinToString("\n").trim())
            }
            if (trimmed.isNotEmpty()) {
                outputLines += trimmed
            }
            linesRead++
        }
        return MarkerReadResult(null, outputLines.joinToString("\n").trim())
    }

    companion object {
        private const val PROBE_TIMEOUT_SECONDS = 4L
        private const val MARKER_READY = "__AURORA_ROOT_READY__"
        private const val MARKER_TAP_DONE = "__AURORA_TAP_DONE__"
        private const val MAX_OUTPUT_LINES_PER_CMD = 64
    }
}
