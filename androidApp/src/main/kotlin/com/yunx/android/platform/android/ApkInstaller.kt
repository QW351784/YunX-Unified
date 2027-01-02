// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// APK 安装：Android 8+ 未知来源权限、7+ FileProvider、旧系统 file:// 兼容。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/app/src/main/AndroidManifest.xml (REQUEST_INSTALL_PACKAGES / FileProvider)
package com.yunx.android.platform.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

class ApkInstaller(private val context: Context) {
    companion object { const val MIME = "application/vnd.android.package-archive" }

    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun uriFor(file: File, authority: String): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) FileProvider.getUriForFile(context, authority, file)
        else Uri.fromFile(file)

    fun install(file: File, authority: String): Boolean = runCatching {
        if (!canInstall()) return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uriFor(file, authority), MIME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
