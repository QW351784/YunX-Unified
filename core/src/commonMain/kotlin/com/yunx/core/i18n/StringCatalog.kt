// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 字符串目录（运行时查表 + 回退简中）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../util/AppStrings.kt、references/YunX-Desktop/.../ui/screens/ *.kt (硬编码中文抽取)
package com.yunx.core.i18n

/** 资源加载器：JVM 读工程 resources 下的分功能 XML，Android 读 res 下对应语言资源。 */
interface StringResourceResolver {
    fun load(language: AppLanguage): Map<String, String>
}

/** 合并后的 5 语言目录；缺 key 一律回退简中，再缺则返回 key 本身（不崩 UI）。 */
class StringCatalog(
    val language: AppLanguage,
    private val entries: Map<String, String>,
    private val fallback: Map<String, String> = emptyMap(),
) {
    operator fun get(key: String): String = entries[key] ?: fallback[key] ?: key
    fun get(key: String, vararg args: Any): String {
        val raw = get(key)
        if (args.isEmpty()) return raw
        var out = raw
        // Android 风格 %1$s / %1$d 占位符
        args.forEachIndexed { index, value -> out = out.replace("%${index + 1}\$s", value.toString()).replace("%${index + 1}\$d", value.toString()) }
        return out
    }
    fun has(key: String): Boolean = entries.containsKey(key) || fallback.containsKey(key)
    fun size(): Int = entries.size
    fun keys(): Set<String> = entries.keys + fallback.keys

    companion object {
        fun create(language: AppLanguage, resolver: StringResourceResolver): StringCatalog = StringCatalog(
            language = language,
            entries = resolver.load(language),
            fallback = if (language == AppLanguage.ZH_HANS) emptyMap() else resolver.load(AppLanguage.ZH_HANS),
        )
    }
}
