// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 开发者信息 JSON 解析（Android 内置 org.json / JVM org.json:json:20240303）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/yunx_flutter/lib/features/support/developer_controller.dart
package com.yunx.core.support

import org.json.JSONArray
import org.json.JSONObject

/** 把服务端 JSON 转成 SupportController 的行格式；解析失败返回空串（调用方回落缓存/内置条目）。 */
object SupportJsonParser {
    fun toLines(json: String): String = runCatching {
        val root = JSONObject(json)
        val arr: JSONArray = root.optJSONArray("data") ?: root.optJSONArray("developers") ?: JSONArray()
        buildString {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                appendLine(listOf(
                    o.optString("name"),
                    o.optString("role"),
                    o.optString("avatarUrl"),
                    o.optString("donateQrUrl"),
                    o.optString("bio").replace('|', ' '),
                ).joinToString("|"))
            }
        }
    }.getOrDefault("")
}
