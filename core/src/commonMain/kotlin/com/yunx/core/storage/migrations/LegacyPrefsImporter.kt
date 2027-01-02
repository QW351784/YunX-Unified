// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 旧偏好文件只读解析
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/prefs/SettingsRepository.kt (SharedPreferences XML)
// references/YunX-Desktop/.../AppContext.kt (.properties/java.util.prefs)
// references/yunx_flutter/lib/data/settings/app_settings.dart (FlutterSharedPreferences)
package com.yunx.core.storage.migrations

import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.KeyValueStorage

/** 只读导入旧偏好；返回值随后交给 SettingsSchemaMigration 做键名/单位统一。 */
object LegacyPrefsImporter {
    /** SharedPreferences XML：string / boolean / int / long / float / string-set。 */
    fun fromXml(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        Regex("""<(string|boolean|int|long|float|string-set)\s+name="([^"]+)"\s+value="([^"]*)"\s*/>""")
            .findAll(text).forEach { out[it.groupValues[2]] = unescape(it.groupValues[3]) }
        Regex("""<string\s+name="([^"]+)">([^<]*)</string>""")
            .findAll(text).forEach { out[it.groupValues[1]] = unescape(it.groupValues[2]) }
        Regex("""<boolean\s+name="([^"]+)"\s+value="(true|false)"\s*/>""")
            .findAll(text).forEach { out[it.groupValues[1]] = it.groupValues[2] }
        Regex("""<(int|long|float)\s+name="([^"]+)"\s+value="([-0-9.]+)"\s*/>""")
            .findAll(text).forEach { out[it.groupValues[2]] = it.groupValues[3] }
        return out
    }

    /** .properties：忽略注释/空行，保留 key=value；兼容 `key:value` 与转义冒号。 */
    fun fromProperties(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        text.lines().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('#') || line.startsWith('!')) return@forEach
            val idx = line.indexOfFirst { it == '=' || it == ':' }
            if (idx <= 0) return@forEach
            out[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
        }
        return out
    }

    /** 把解析结果写入统一存储（只写旧键名，迁移由 SettingsSchemaMigration 完成）。 */
    fun apply(values: Map<String, String>, storage: KeyValueStorage): Int {
        var n = 0
        values.forEach { (key, value) ->
            if (storage.read(key) == null) {
                storage.write(key, value)
                n++
            }
        }
        return n
    }

    /** 探测并导入：文件不存在返回 0；不修改旧文件。 */
    fun importFile(path: String, files: FileAccess, storage: KeyValueStorage): Int {
        val text = files.readText(path) ?: return 0
        val values = if (path.endsWith(".xml")) fromXml(text) else fromProperties(text)
        return apply(values, storage)
    }

    private fun unescape(value: String): String = value
        .replace("\\n", "\n").replace("\\\\", "\\").replace("&amp;", "&")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
}
