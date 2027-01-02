// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// 系统分享 / 选中文本 / 打开方式入口的统一 Intent 构造。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/data/system/link_open.dart、deep_links.dart
// references/YunX/.../util/DeepLinks.kt
package com.yunx.android.platform.android

import android.content.Context
import android.content.Intent

class SystemShare(private val context: Context) {
    fun shareLink(url: String, title: String = "云析分享链接") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, url); putExtra(Intent.EXTRA_TITLE, title)
        }
        context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** 选中文本（PROCESS_TEXT）回传的解析结果，交回 DeepLinks.handle 统一处理。 */
    fun processTextIntent(text: String): Intent = Intent().apply { putExtra(Intent.EXTRA_PROCESS_TEXT, text); action = Intent.ACTION_PROCESS_TEXT }

    fun openUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(Intent.createChooser(intent, "打开方式"))
    }
}
