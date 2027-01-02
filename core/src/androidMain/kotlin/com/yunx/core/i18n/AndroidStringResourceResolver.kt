// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Android 5 语言资源加载
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/app/src/main/res/values*/strings*.xml、util/AppStrings.kt
package com.yunx.core.i18n

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** 按 AppLanguage 切换 Configuration.locale 后读取 <string> 资源（Android values-* 底本）。 */
class AndroidStringResourceResolver(
    private val context: Context,
    private val keyToResId: (String) -> Int,
    private val keys: Set<String> = StringCatalogKeys.ALL,
) : StringResourceResolver {
    override fun load(language: AppLanguage): Map<String, String> {
        val locale = when (language) {
            AppLanguage.ZH_HANS -> Locale.SIMPLIFIED_CHINESE
            AppLanguage.ZH_HANT -> Locale.TRADITIONAL_CHINESE
            AppLanguage.EN -> Locale.ENGLISH
            AppLanguage.JA -> Locale.JAPANESE
            AppLanguage.FR -> Locale.FRENCH
        }
        val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
        val localized = context.createConfigurationContext(config).resources
        return keys.associateWith { key ->
            val id = keyToResId(key)
            if (id == 0) key else runCatching { localized.getString(id) }.getOrDefault(key)
        }
    }
}

/** 运行时按 key 读取资源（Compose 两端统一用 StringCatalog 的 key 口径）。 */
object StringCatalogKeys {
    val ALL: Set<String> get() = com.yunx.core.settings.SettingsSchema.specs.map { it.labelKey }.filter { it.isNotEmpty() }.toSet()
}
