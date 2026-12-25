// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.ui.feature.settings.home.catalog

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.rosan.installer.ui.activity.InstallerActivity
import java.io.File
import timber.log.Timber

object AuroraCatalogInstallLauncher {
    fun launchInstaller(context: Context, filePath: String, format: String): Boolean {
        val file = File(filePath)
        if (!file.isFile) {
            Timber.e("Cannot launch InstallerActivity: file does not exist at $filePath")
            return false
        }

        return try {
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, file)
            val mimeType = when {
                format.equals("apk", ignoreCase = true) || file.name.endsWith(".apk", ignoreCase = true) ->
                    "application/vnd.android.package-archive"

                format.equals("zip", ignoreCase = true) || file.name.endsWith(".zip", ignoreCase = true) ->
                    "application/zip"

                else -> "application/octet-stream"
            }

            val intent = Intent(context, InstallerActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                setDataAndType(contentUri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Timber.e(e, "Failed to launch InstallerActivity for $filePath")
            false
        }
    }
}
