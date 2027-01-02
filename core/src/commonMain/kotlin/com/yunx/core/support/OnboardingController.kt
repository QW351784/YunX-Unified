// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 首次引导
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../ui/screens/OnboardingScreen.kt、OnboardingPermissionPage.kt
// references/yunx_flutter/lib/features/onboarding/onboarding_page.dart、test/onboarding_test.dart
// references/YunX-Desktop/.../ui/screens/OnboardingScreen.kt
package com.yunx.core.support

import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.SettingsStore
import com.yunx.core.settings.SettingPlatform

/** 引导页步骤（平台专属步骤按平台显示）。 */
enum class OnboardingStep(val titleKey: String, val bodyKey: String, val platform: SettingPlatform = SettingPlatform.BOTH) {
    WELCOME("onboarding_welcome_title", "onboarding_welcome_body"),
    PARSE("onboarding_parse_title", "onboarding_parse_body"),
    DOWNLOAD("onboarding_download_title", "onboarding_download_body"),
    STORAGE("onboarding_storage_title", "onboarding_storage_body"),
    NOTIFICATION("onboarding_notification_title", "onboarding_notification_body", SettingPlatform.ANDROID),
    PERMISSION("onboarding_permission_title", "onboarding_permission_body", SettingPlatform.ANDROID),
    DESKTOP_TRAY("onboarding_desktop_tray_title", "onboarding_desktop_tray_body", SettingPlatform.WINDOWS),
    FINISH("onboarding_finish_title", "onboarding_finish_body"),
}

class OnboardingController(
    private val settings: SettingsStore,
    private val platform: SettingPlatform,
) {
    fun steps(): List<OnboardingStep> = OnboardingStep.values().filter { it.platform == SettingPlatform.BOTH || it.platform == platform }
    fun shouldShow(): Boolean = !settings.getBoolean(SettingsKeys.ONBOARDING_SHOWN)
    fun markShown() { settings.setBoolean(SettingsKeys.ONBOARDING_SHOWN, true) }
    /** 从设置页「重新查看引导」入口进入，不修改已读标记。 */
    fun replay(): List<OnboardingStep> = steps()
}
