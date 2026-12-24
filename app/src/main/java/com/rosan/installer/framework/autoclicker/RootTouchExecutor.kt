// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.framework.autoclicker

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

internal class RootTouchExecutor {
    private val lock = Any()
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null

    suspend fun probeRoot(): Boolean = withContext(Dispatchers.IO) {
        val candidates = listOf(
            listOf(SHELL_ROOT, SU_ARGS, "-c", "id"),
            listOf(SHELL_ROOT, "-c", "id"),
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

        val candidates = listOf(
            listOf(SHELL_ROOT, SU_ARGS),
            listOf(SHELL_ROOT),
        )
        for (cmd in candidates) {
            try {
                val proc = ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .start()
                val out = BufferedWriter(OutputStreamWriter(proc.outputStream))
                val inp = BufferedReader(InputStreamReader(proc.inputStream))

                out.write("echo $MARKER_READY\n")
                out.flush()

                val line = readUntilMarker(inp, MARKER_READY)
                if (line) {
                    process = proc
                    writer = out
                    reader = inp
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

    fun dispatchTap(x: Int, y: Int, pressDurationMs: Long): Boolean =
        dispatchCommand(buildRootTouchCommand(x = x, y = y, pressDurationMs = pressDurationMs))

    fun dispatchSwipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): Boolean =
        dispatchCommand(
            buildRootSwipeCommand(
                startX = startX,
                startY = startY,
                endX = endX,
                endY = endY,
                durationMs = durationMs,
            ),
        )

    private fun dispatchCommand(touchCmd: String): Boolean = synchronized(lock) {
        if (!isSessionAliveLocked() && !openSession()) {
            return false
        }
        val out = writer ?: return false
        val inp = reader ?: return false
        return try {
            out.write("$touchCmd; echo $MARKER_TAP_DONE\n")
            out.flush()
            val ok = readUntilMarker(inp, MARKER_TAP_DONE)
            if (!ok) {
                closeSessionLocked()
            }
            ok
        } catch (e: Exception) {
            Timber.w(e, "Root touch dispatch failed for command: $touchCmd")
            closeSessionLocked()
            false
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

    private fun readUntilMarker(reader: BufferedReader, marker: String): Boolean {
        var linesRead = 0
        while (linesRead < MAX_OUTPUT_LINES_PER_CMD) {
            val line = reader.readLine() ?: return false
            if (line.trim() == marker) return true
            linesRead++
        }
        return false
    }

    companion object {
        private const val PROBE_TIMEOUT_SECONDS = 4L
        private const val MARKER_READY = "__AURORA_ROOT_READY__"
        private const val MARKER_TAP_DONE = "__AURORA_TAP_DONE__"
        private const val MAX_OUTPUT_LINES_PER_CMD = 64
    }
}
