// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 深链接/打开方式/系统分享/选中文本的统一文本解析（不依赖 android.content.Intent，可 JVM 单测）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../util/DeepLinks.kt、app/src/test/.../DeepLinksTest.kt
// references/yunx_flutter/lib/data/system/deep_links.dart、link_open.dart
package com.yunx.core.cloud

/** 10 平台链接域名 → CloudPlatform，未在列表里的链接不抢处理。 */
object LinkTextParser {
    private val URL = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)

    /** 从若干候选文本（dataString / EXTRA_TEXT / EXTRA_PROCESS_TEXT）里提取第一个网址。 */
    fun extract(vararg candidates: String?): String? =
        candidates.filterNotNull().firstNotNullOfOrNull { URL.find(it)?.value }

    fun platformOf(url: String): CloudPlatform? = when {
        "pan.quark.cn" in url -> CloudPlatform.QUARK
        "drive.uc.cn" in url -> CloudPlatform.UC
        "pan.xunlei.com" in url -> CloudPlatform.XUNLEI
        "pan.baidu.com" in url || "yun.baidu.com" in url -> CloudPlatform.BAIDU
        "yun.139.com" in url -> CloudPlatform.C139
        "www.123pan.com" in url || "123pan.cn" in url -> CloudPlatform.PAN123
        "115.com" in url || "115cdn.com" in url -> CloudPlatform.PAN115
        "guangya" in url -> CloudPlatform.GUANGYA
        "www.ilanzou.com" in url -> CloudPlatform.ILANZOU
        "lanzou" in url || "woozooo.com" in url -> CloudPlatform.LANZOU
        else -> null
    }

    /** 深链接按平台开关：未启用（LinkOpenTargets）时返回 null，交给浏览器。 */
    fun handle(candidates: List<String?>, enabled: (CloudPlatform) -> Boolean = { true }): Pair<CloudPlatform, String>? {
        val url = extract(*candidates.toTypedArray()) ?: return null
        val platform = platformOf(url) ?: return null
        return if (enabled(platform)) platform to url else null
    }
}
