// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 关于页信息
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../ui/screens/AboutScreen.kt、references/YunX-Desktop/.../ui/screens/AboutScreen.kt
// references/yunx_flutter/lib/features/settings/about_page.dart
package com.yunx.core.support

/** 关于页数据（两端一致）；长按进入开发调试入口由 UI 层调用 DiagnosticLogViewModel。 */
data class AboutInfo(
    val appName: String = "云析 YunX",
    val version: String,
    val platform: String,
    val license: String = "AGPL-3.0-or-later",
    val upstream: List<String> = listOf(
        "YunX（Android 版）v1.3.1 · CYQawa",
        "yunx_flutter（Flutter 版）1.0.0-beta+1 · CYQawa",
        "YunX-Desktop（Windows 版）v1.3.5 · tidain",
    ),
    val repository: String = "https://github.com/CYQawa/YunX",
    val supportedPlatforms: List<String> = listOf(
        "夸克", "UC", "迅雷", "百度网盘", "139", "123", "115", "光鸭", "蓝奏云", "蓝奏云优享版",
    ),
    val supportedVideoPlatforms: List<String> = listOf(
        "抖音", "快手", "微博", "小红书", "AcFun", "哔哩哔哩", "Pixiv", "微信公众平台",
    ),
)

/** 关于页可点击项。 */
enum class AboutAction(val labelKey: String) {
    PROJECT_REPO("about_project_repo"),
    LICENSE("about_license"),
    CHECK_UPDATE("about_check_update"),
    EXPORT_LOG("settings_export_log"),
    DEVELOPER_DEBUG("about_developer_debug"),
}
