// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 主题 / 动态取色 / 图标变体 / 语言
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../ui/theme/ThemeController.kt、ThemeScreen.kt、LanguageScreen.kt
// references/YunX-Desktop/.../ui/theme/ThemeController.kt、ui/screens/ThemeScreen.kt
// references/yunx_flutter/lib/features/settings/theme_page.dart
package com.yunx.core.i18n

import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.SettingsStore

/** 主题快照（两端 Compose 主题直接消费，语义一致）。 */
data class ThemeState(
    val language: AppLanguage,
    val mode: Int,                 // 0=跟随系统 1=浅色 2=深色
    val colorMode: Int,            // 0/1=默认蓝色 2=自定义种子色
    val seedColor: Long,
    val dynamicColor: Boolean,     // Android 12+ 壁纸取色；Windows 恒 false
    val iconVariant: Int,
    val reduceMotion: Boolean,
    val systemSeedColor: Long = 0L,
) {
    /** 实际使用的种子色：动态取色可用时优先系统色。 */
    val effectiveSeedColor: Long
        get() = when {
            colorMode == 2 -> seedColor
            dynamicColor && systemSeedColor != 0L -> systemSeedColor
            else -> 0xFF415F91L
        }
}

/** 主题/语言控制器：两端共用一份状态与写入口径。 */
class ThemeController(private val store: SettingsStore) {
    fun state(systemSeedColor: Long = 0L): ThemeState = ThemeState(
        language = AppLanguage.fromTag(store.get(SettingsKeys.LANGUAGE)),
        mode = store.getInt(SettingsKeys.THEME_MODE),
        colorMode = store.getInt(SettingsKeys.THEME_COLOR_MODE),
        seedColor = store.getLong(SettingsKeys.THEME_SEED_COLOR),
        dynamicColor = store.getBoolean(SettingsKeys.DYNAMIC_COLOR_ENABLED),
        iconVariant = store.getInt(SettingsKeys.APP_ICON_VARIANT),
        reduceMotion = store.getBoolean(SettingsKeys.REDUCE_MOTION),
        systemSeedColor = systemSeedColor,
    )

    /** 切换语言立即生效（不重启），由两端重组界面实现。 */
    fun setLanguage(language: AppLanguage) { store.set(SettingsKeys.LANGUAGE, language.tag) }
    fun setMode(mode: Int) { store.set(SettingsKeys.THEME_MODE, mode.toString()) }
    fun setDynamicColor(enabled: Boolean) { store.setBoolean(SettingsKeys.DYNAMIC_COLOR_ENABLED, enabled) }
    fun setIconVariant(variant: Int) { store.set(SettingsKeys.APP_ICON_VARIANT, variant.toString()) }
    fun setReduceMotion(enabled: Boolean) { store.setBoolean(SettingsKeys.REDUCE_MOTION, enabled) }

    /** 自定义种子色时把主题色模式一并切到「自定义」（与 Flutter setThemeSeedColor 一致）。 */
    fun setSeedColor(argb: Long) {
        store.set(SettingsKeys.THEME_SEED_COLOR, argb.toString())
        store.set(SettingsKeys.THEME_COLOR_MODE, "2")
    }
    fun resetTheme() {
        listOf(SettingsKeys.THEME_MODE, SettingsKeys.THEME_COLOR_MODE, SettingsKeys.THEME_SEED_COLOR,
            SettingsKeys.DYNAMIC_COLOR_ENABLED, SettingsKeys.APP_ICON_VARIANT, SettingsKeys.REDUCE_MOTION)
            .forEach { key -> com.yunx.core.settings.SettingsSchema.spec(key)?.let { store.set(key, it.default) } }
    }
}
