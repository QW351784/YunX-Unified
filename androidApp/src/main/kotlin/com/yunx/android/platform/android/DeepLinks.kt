// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// 深链接 / 打开方式 / 系统分享 / 选中文本的 Intent 收敛与文本提取（纯逻辑可单测）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../util/DeepLinks.kt、app/src/test/.../DeepLinksTest.kt
// references/yunx_flutter/lib/data/system/deep_links.dart、link_open.dart、open_url.dart
package com.yunx.android.platform.android

import android.content.Intent

object DeepLinks {
    /** 从 ACTION_VIEW / ACTION_SEND / PROCESS_TEXT 里提取第一个网址（口径统一在 core LinkTextParser）。 */
    fun extract(intent: Intent?): String? {
        if (intent == null) return null
        return com.yunx.core.cloud.LinkTextParser.extract(
            intent.dataString,
            intent.getStringExtra(Intent.EXTRA_TEXT),
            intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString(),
        )
    }

    fun isResolveIntent(intent: Intent?): Boolean = intent != null && when (intent.action) {
        Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_PROCESS_TEXT -> extract(intent) != null
        else -> false
    }

    /** 平台 key 由 LinkOpenTarget 决定；不在 10 平台的链接不抢处理。 */
    fun platformOf(url: String): String? =
        com.yunx.core.cloud.LinkTextParser.platformOf(url)?.key

    /** 打开方式/系统分享/选中文本统一走这里，避免三个入口解析出不同链接。 */
    fun handle(intent: Intent?): Pair<String, String>? {
        val candidates = listOfNotNull(
            intent?.dataString,
            intent?.getStringExtra(Intent.EXTRA_TEXT),
            intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString(),
        )
        val result = com.yunx.core.cloud.LinkTextParser.handle(candidates) ?: return null
        return result.first.key to result.second
    }
}
