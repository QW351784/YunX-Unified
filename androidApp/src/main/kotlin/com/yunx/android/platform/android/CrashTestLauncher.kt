// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// 崩溃测试页跳转（开发调试入口，长按版本号由 AI-5 关于页触发）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../crash/{CrashHandler,CrashActivity}.kt
package com.yunx.android.platform.android

import android.content.Context
import android.content.Intent

class CrashTestLauncher(private val context: Context) {
    companion object { const val ACTIVITY = "com.yunx.android.platform.android.CrashTestActivity" }

    fun launch(): Boolean = runCatching {
        context.startActivity(Intent().setClassName(context, ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
