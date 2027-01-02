// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// 轻量悬浮解析宿主：悬浮窗权限引导 + 透明 Activity 入口；解析业务归 AI-1。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../ui/resolve/FloatResolveActivity.kt
package com.yunx.android.platform.android

import android.content.Context
import android.content.Intent
import android.provider.Settings

class FloatResolveHost(private val context: Context) {
    companion object { const val ACTIVITY = "com.yunx.android.platform.android.FloatResolveActivity" }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun launch(link: String? = null): Boolean = runCatching {
        val intent = Intent().apply {
            setClassName(context, ACTIVITY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            link?.let { putExtra("yunx.resolve.link", it) }
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun openOverlaySettings(): Boolean = runCatching {
        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
