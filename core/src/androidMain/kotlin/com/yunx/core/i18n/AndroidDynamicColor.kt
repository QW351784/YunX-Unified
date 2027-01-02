// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Android 12+ 动态取色
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../ui/theme/ThemeController.kt、references/yunx_flutter/lib/data/settings/app_settings.dart (systemSeedColor)
package com.yunx.core.i18n

import android.os.Build

/** 系统壁纸取色种子色；0 表示不可用（与 Flutter _systemSeedColor 同口径）。 */
fun interface SystemSeedColorProvider { fun systemSeedColor(): Long }

object AndroidDynamicColor {
    fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    /** 由 AI-3 的平台接口或 App 层注入 dynamicColorScheme 的主色；不可用时返回 0。 */
    fun resolve(provider: SystemSeedColorProvider): Long = if (supported()) provider.systemSeedColor() else 0L
}
