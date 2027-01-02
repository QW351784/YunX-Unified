// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 两端设置/管理页统一模型
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../ui/screens/SettingsScreen.kt、LanguageScreen.kt、ThemeScreen.kt
// references/YunX-Desktop/.../ui/screens/{Settings,Theme,StorageDirectory,About,Support}Screen.kt
// references/yunx_flutter/lib/features/settings/ *
package com.yunx.core.settings


/** 设置主页与二级页路由；两端共用同一套 key，保证功能清单一致。 */
enum class SettingsRoute(
    val labelKey: String,
    val group: SettingGroup? = null,
    val windowsOnly: Boolean = false,
    val androidOnly: Boolean = false,
) {
    HOME("settings_title"),
    DOWNLOAD("settings_download_settings", SettingGroup.DOWNLOAD),
    THREADS("settings_download_threads"),
    NETWORK_UPDATE("settings_network_update", SettingGroup.NETWORK),
    STORAGE("settings_storage_directory", SettingGroup.STORAGE),
    ENGINES("settings_engine_management"),
    EXPERIMENTAL("settings_experimental_features", SettingGroup.DOWNLOAD),
    DEBUG("settings_download_debug"),
    LINK_OPEN("settings_link_open"),
    LANGUAGE("settings_language", SettingGroup.APPEARANCE),
    THEME("theme_title", SettingGroup.APPEARANCE),
    ABOUT("settings_about_app"),
    SUPPORT("settings_support_dev"),
    ANNOUNCEMENTS("settings_announcements"),
    ONBOARDING("settings_onboarding"),
    AUTH_BACKUP("settings_auth_backup"),
    LOGS("settings_export_log"),
    DIAGNOSTICS("settings_diagnostics", SettingGroup.DIAGNOSTICS),
    CLOSE_BEHAVIOR("settings_close_behavior", windowsOnly = true),
    WINDOW("settings_window_position", windowsOnly = true),
    ANDROID_SYSTEM("settings_android_system", SettingGroup.ANDROID, androidOnly = true),
}

/** 一条可渲染的设置项（Compose 两端直接消费，不需要各端再解析 schema）。 */
data class SettingsItem(
    val spec: SettingSpec,
    val value: String,
    val label: String,
    val summary: String,
)

/** 设置页状态：平台专属项按平台显示，语义与默认值由 common schema 保证。 */
class SettingsPageModel(
    private val store: ValidatingSettingsStore,
    private val strings: (key: String) -> String,
) {
    fun routes(isWindows: Boolean): List<SettingsRoute> =
        SettingsRoute.values().filter { if (isWindows) !it.androidOnly else !it.windowsOnly }

    fun items(route: SettingsRoute): List<SettingsItem> {
        val group = route.group
        val specs = if (group != null) store.visibleSpecs(group)
            else when (route) {
                SettingsRoute.HOME -> emptyList()
                else -> emptyList()
            }
        return specs.map { spec ->
            SettingsItem(
                spec = spec,
                value = store.get(spec.key),
                label = strings(spec.labelKey).ifEmpty { spec.key },
                summary = if (spec.summaryKey.isEmpty()) "" else strings(spec.summaryKey),
            )
        }
    }

    fun submit(item: SettingsItem, value: String): SetResult = store.set(item.spec.key, value)
    fun confirm(item: SettingsItem, value: String): SettingsConfirmation = store.requestConfirmation(item.spec.key, value)
    fun reset(route: SettingsRoute) = store.resetToDefaults(route.group?.name)
}
