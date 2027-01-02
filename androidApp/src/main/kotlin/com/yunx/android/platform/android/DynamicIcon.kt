// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// 应用图标变体（activity-alias 启停）与 Android 12+ 动态取色资源适配。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../ui/screens/ThemeScreen.kt (图标变体/动态取色)
// references/yunx_flutter/lib/data/settings/app_settings.dart (systemSeedColor)
// AI-5 设置键: appIconVariant / dynamicColorEnabled / themeSeedColor
package com.yunx.android.platform.android

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.yunx.core.cloud.AndroidCloudHost
import com.yunx.core.cloud.CloudSettingKeys

/** 与 AndroidManifest.xml 的 activity-alias 名称一致；一次只启用一个。 */
enum class IconVariant(val alias: String) {
    DEFAULT("com.yunx.android.icon.Default"),
    CLASSIC("com.yunx.android.icon.Classic"),
    MONO("com.yunx.android.icon.Mono"),
}

class DynamicIcon(private val context: Context) {
    fun current(): IconVariant = IconVariant.entries.firstOrNull { variant ->
        context.packageManager.getComponentEnabledSetting(ComponentName(context, variant.alias)) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    } ?: IconVariant.DEFAULT

    fun apply(variant: IconVariant) {
        IconVariant.entries.forEach { item ->
            val state = if (item == variant) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            context.packageManager.setComponentEnabledSetting(ComponentName(context, item.alias), state, PackageManager.DONT_KILL_APP)
        }
    }

    /** 动态取色：AI-5 的 themeSeedColor/dynamicColorEnabled 通过这里落到 Android 宿主。 */
    fun seedColor(enabled: Boolean, themeSeedColor: Long, settings: com.yunx.core.cloud.CloudSettingsReader): Long {
        if (!enabled || !AndroidCloudHost.dynamicColorSupported()) return 0L
        return if (themeSeedColor != 0L) themeSeedColor else AndroidCloudHost.systemSeedColor()
    }

    fun keys() = listOf(CloudSettingKeys.APP_ICON_VARIANT, CloudSettingKeys.DYNAMIC_COLOR_ENABLED)
}
