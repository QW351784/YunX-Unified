// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 5 语言
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/app/src/main/res/values*/strings*.xml、ui/theme/AppLanguage.kt
package com.yunx.core.i18n

/** 契约键 language 的 5 个取值与 Android 资源目录名一一对应。 */
enum class AppLanguage(val tag: String, val resourceDir: String, val displayNameKey: String) {
    ZH_HANS("zh-Hans", "values", "language_zh_hans"),
    ZH_HANT("zh-Hant", "values-b+zh+Hant", "language_zh_hant"),
    EN("en", "values-en", "language_en"),
    JA("ja", "values-ja", "language_ja"),
    FR("fr", "values-fr", "language_fr");

    companion object {
        fun fromTag(tag: String?): AppLanguage = values().firstOrNull { it.tag == tag } ?: ZH_HANS
    }
}
