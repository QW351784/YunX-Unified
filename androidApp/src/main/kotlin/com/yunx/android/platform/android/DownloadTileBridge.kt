// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// 快捷设置磁贴宿主桥：声明与点击入口归 AI-3，下载服务/通知/锁屏继续实现归 AI-4（Manifest 由 AI-3 合并）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../ui/tile/DownloadTileService.kt
// docs/YunX-Unified分工说明.md §3/§4.1 (下载前台服务例外归 AI-4，Manifest 条目交 AI-3 合并)
package com.yunx.android.platform.android

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.service.quicksettings.TileService

/** 磁贴组件名与 AndroidManifest.xml 的 service 声明一致。 */
class DownloadTileBridge(private val context: Context) {
    companion object { const val TILE_SERVICE = "com.yunx.android.platform.android.YunXDownloadTileService" }

    fun component(): ComponentName = ComponentName(context, TILE_SERVICE)

    fun enabled(): Boolean =
        context.packageManager.getComponentEnabledSetting(component()) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    fun setEnabled(value: Boolean) {
        val state = if (value) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        context.packageManager.setComponentEnabledSetting(component(), state, PackageManager.DONT_KILL_APP)
    }

    /** 长按磁贴打开应用（QS_TILE_PREFERENCES intent-filter 由 Manifest 提供）。 */
    fun preferencesIntent(): Intent = Intent(TileService.ACTION_QS_TILE_PREFERENCES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** 请求刷新磁贴状态；实际下载进度由 AI-4 的 DownloadService 通知桥写入。 */
    fun requestListeningState() {
        runCatching { TileService.requestListeningState(context, component()) }
    }
}
