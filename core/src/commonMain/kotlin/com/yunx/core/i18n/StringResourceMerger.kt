// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 分功能字符串资源合并与 5 语言同步校验
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: docs/公共接口契约与工程结构.md §1.4 (字符串资源按功能拆文件、第 5 项负责 5 语言同步检查)
// references/YunX/app/src/main/res/values*/strings_*.xml
package com.yunx.core.i18n

/** 9 个功能资源文件；其他 AI 不往这些文件里加 key，只交自己的 strings_<功能>.xml。 */
object StringResourceFiles {
    val SETTINGS_FILES = listOf(
        "strings_settings.xml", "strings_theme.xml", "strings_about.xml",
        "strings_support.xml", "strings_announcements.xml", "strings_onboarding.xml",
        "strings_diagnostics.xml", "strings_storage.xml", "strings_network.xml", "strings_desktop.xml",
    )
}

/** 校验结果：缺 key / 多 key / 重复 key / 占位符不一致 / 空值。 */
data class ResourceValidation(
    val missing: Map<AppLanguage, List<String>> = emptyMap(),
    val extra: Map<AppLanguage, List<String>> = emptyMap(),
    val duplicates: List<String> = emptyList(),
    val placeholderMismatch: List<String> = emptyList(),
    val emptyValues: List<String> = emptyList(),
) {
    val ok: Boolean get() = missing.isEmpty() && extra.isEmpty() && duplicates.isEmpty() && placeholderMismatch.isEmpty() && emptyValues.isEmpty()
    fun summary(): String = if (ok) "5 语言资源完整一致" else buildString {
        appendLine("缺失=${missing.values.sumOf { it.size }} 多余=${extra.values.sumOf { it.size }} 重复=${duplicates.size} 占位符=${placeholderMismatch.size} 空值=${emptyValues.size}")
        missing.forEach { (lang, keys) -> appendLine("${lang.tag} 缺: ${keys.joinToString()}") }
        extra.forEach { (lang, keys) -> appendLine("${lang.tag} 多: ${keys.joinToString()}") }
        if (duplicates.isNotEmpty()) appendLine("重复: ${duplicates.joinToString()}")
        if (placeholderMismatch.isNotEmpty()) appendLine("占位符不一致: ${placeholderMismatch.joinToString()}")
        if (emptyValues.isNotEmpty()) appendLine("空值: ${emptyValues.joinToString()}")
    }
}

/**
 * 输入：语言 → 功能文件名 → (key → value)。
 * 以简中（values）为基准：每种语言的 key 集合必须完全一致，占位符 `%1$s`/`%1$d` 个数与编号一致。
 */
object StringResourceMerger {
    fun merge(byLanguage: Map<AppLanguage, Map<String, Map<String, String>>>): Map<AppLanguage, Map<String, String>> =
        byLanguage.mapValues { (_, files) ->
            LinkedHashMap<String, String>().apply { files.values.forEach { putAll(it) } }
        }

    fun validate(byLanguage: Map<AppLanguage, Map<String, Map<String, String>>>): ResourceValidation {
        val base = byLanguage[AppLanguage.ZH_HANS].orEmpty().values.fold(emptyMap<String, String>()) { acc, m -> acc + m }
        val missing = LinkedHashMap<AppLanguage, List<String>>()
        val extra = LinkedHashMap<AppLanguage, List<String>>()
        val placeholderMismatch = mutableListOf<String>()
        val emptyValues = mutableListOf<String>()
        AppLanguage.values().forEach { lang ->
            val files = byLanguage[lang] ?: return@forEach
            val flat = files.values.fold(emptyMap<String, String>()) { acc, m -> acc + m }
            val lack = base.keys - flat.keys
            val ex = flat.keys - base.keys
            if (lack.isNotEmpty()) missing[lang] = lack.sorted()
            if (ex.isNotEmpty()) extra[lang] = ex.sorted()
            flat.forEach { (key, value) ->
                if (value.isBlank()) emptyValues.add("${lang.tag}/$key")
                val expected = placeholders(base[key].orEmpty())
                if (expected != placeholders(value)) placeholderMismatch.add("${lang.tag}/$key")
            }
        }
        // 同一语言不同功能文件里出现同名 key = 合并时静默覆盖，必须报出来
        val duplicates = byLanguage.flatMap { (lang, files) ->
            val seen = mutableSetOf<String>()
            val dup = mutableListOf<String>()
            files.values.forEach { m -> m.keys.forEach { k -> if (!seen.add(k)) dup.add("${lang.tag}/$k") } }
            dup
        }.distinct()
        return ResourceValidation(missing, extra, duplicates, placeholderMismatch, emptyValues)
    }

    /** 取占位符编号与类型（%1$s、%1$d），顺序无关但集合必须一致。 */
    fun placeholders(text: String): Set<String> = Regex("""%(\d+)\$([sd])""").findAll(text)
        .map { "${it.groupValues[1]}:${it.groupValues[2]}" }.toSet()
}
