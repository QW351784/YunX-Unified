// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// 权限引导：通知/所有文件访问/安装未知来源/电池优化，按 API 级别分级。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../util/PermissionState.kt、ui/screens/OnboardingPermissionPage.kt
package com.yunx.android.platform.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

enum class PermissionKind { NOTIFICATIONS, ALL_FILES, INSTALL_PACKAGES, BATTERY }

data class PermissionStatus(val kind: PermissionKind, val granted: Boolean, val settingsAction: String?)

class PermissionGuide(private val context: Context) {
    fun status(kind: PermissionKind): PermissionStatus = when (kind) {
        PermissionKind.NOTIFICATIONS -> {
            val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            else true
            PermissionStatus(kind, granted, Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        }
        PermissionKind.ALL_FILES -> {
            val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
            else ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            PermissionStatus(kind, granted, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION else null)
        }
        PermissionKind.INSTALL_PACKAGES -> PermissionStatus(
            kind,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.packageManager.canRequestPackageInstalls() else true,
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        )
        PermissionKind.BATTERY -> PermissionStatus(kind, BatteryOptimization(context).isIgnoring(), Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
    }

    fun all(): List<PermissionStatus> = PermissionKind.entries.map(::status)

    /** 只跳系统设置页，不弹运行时权限对话框（运行时权限由各页面自己 request）。 */
    fun openSettings(kind: PermissionKind): Boolean = runCatching {
        val action = status(kind).settingsAction ?: return false
        val intent = Intent(action).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (action != Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            } else {
                putExtra("package", context.packageName)
            }
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
