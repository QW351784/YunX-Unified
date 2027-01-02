// YunX-Unified (云析) · AGPL-3.0-or-later
// 桌面端 5 语言文案统一入口：资源 key 命中时按当前语言显示，缺失时回退中文兜底。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
package com.yunx.desktop

import com.yunx.core.i18n.StringCatalog

object DesktopStrings {
    @Volatile
    var catalog: StringCatalog? = null

    fun t(key: String, fallback: String): String {
        val c = catalog ?: return fallback
        return if (c.has(key)) c[key] else fallback
    }

    fun f(key: String, fallback: String, vararg args: Any): String {
        val c = catalog
        val raw = if (c != null && c.has(key)) c[key] else fallback
        var out = raw
        args.forEachIndexed { index, value ->
            out = out.replace("%${index + 1}\$s", value.toString()).replace("%${index + 1}\$d", value.toString())
        }
        return out
    }
}
