// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// 深链接按平台开关：activity-alias + PackageManager.setComponentEnabledSetting（清单里无法运行时改 filter）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/app/src/main/AndroidManifest.xml (10 个 activity-alias 注释)
// references/yunx_flutter/lib/data/system/link_open.dart、lib/features/settings/link_open_page.dart
package com.yunx.android.platform.android

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** alias 类名必须与 AndroidManifest.xml 逐字一致。 */
enum class LinkOpenTarget(val alias: String, val platform: String) {
    QUARK("com.yunx.android.link.QuarkLink", "quark"),
    UC("com.yunx.android.link.UcLink", "uc"),
    XUNLEI("com.yunx.android.link.XunleiLink", "xunlei"),
    BAIDU("com.yunx.android.link.BaiduLink", "baidu"),
    C139("com.yunx.android.link.C139Link", "c139"),
    PAN123("com.yunx.android.link.Pan123Link", "pan123"),
    PAN115("com.yunx.android.link.Pan115Link", "pan115"),
    GUANGYA("com.yunx.android.link.GuangyaLink", "guangya"),
    LANZOU("com.yunx.android.link.LanzouLink", "lanzou"),
    ILANZOU("com.yunx.android.link.ILanzouLink", "ilanzou"),
}

class LinkOpenTargets(private val context: Context) {
    companion object { const val PREF = "yunx_link_open" }
    private val prefs get() = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    private val pm get() = context.packageManager

    fun enabled(target: LinkOpenTarget): Boolean =
        pm.getComponentEnabledSetting(ComponentName(context, target.alias)) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    fun setEnabled(target: LinkOpenTarget, value: Boolean) {
        val state = if (value) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        pm.setComponentEnabledSetting(ComponentName(context, target.alias), state, PackageManager.DONT_KILL_APP)
        prefs.edit().putBoolean(target.platform, value).apply()
    }

    fun states(): Map<LinkOpenTarget, Boolean> = LinkOpenTarget.entries.associateWith(::enabled)
}
