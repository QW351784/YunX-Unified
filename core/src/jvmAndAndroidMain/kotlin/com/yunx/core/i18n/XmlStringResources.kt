// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — strings_*.xml 只读解析（Android / JVM 共用）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/app/src/main/res/values*/strings*.xml
// 工具链: 纯 Kotlin 解析，避免 commonMain 引入平台 XML 库；org.json 只用于公告/开发者接口。
package com.yunx.core.i18n

/** 解析 Android 风格 <resources> 文件，支持 <string>、<string-array>、<plurals> 的 item。 */
object XmlStringResources {
    private val stringTag = Regex("""<string\s+name="([^"]+)"\s*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
    private val arrayItem = Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
    private val comments = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)

    fun parse(xml: String): Map<String, String> {
        val clean = comments.replace(xml, "")
        val out = LinkedHashMap<String, String>()
        stringTag.findAll(clean).forEach { match ->
            val key = match.groupValues[1]
            val raw = match.groupValues[2]
            // string-array / plurals 的 item 合并为换行分隔，供 UI 侧按需拆分
            val items = arrayItem.findAll(raw).map { unescape(it.groupValues[1].trim()) }.toList()
            out[key] = if (items.isNotEmpty()) items.joinToString("\n") else unescape(raw.trim())
        }
        return out
    }

    fun unescape(value: String): String = value
        .replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"").replace("\\\\", "\\")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'")
}
