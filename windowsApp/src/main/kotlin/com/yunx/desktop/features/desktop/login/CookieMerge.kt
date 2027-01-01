// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 来源：references/YunX-Desktop ui/jcef/JcefLoginPane.kt 的 mergeCookiesByName（04bdd5c）。
// AI-2 拆分：纯函数独立成文件，便于脱离 JCEF 环境单测（MergeCookiesByNameTest）。
package com.yunx.desktop.features.desktop.login

/**
 * 按 Cookie 名去重：同名只保留最后一次出现的值，保持各名称首次出现的顺序。
 *
 * CEF 全局 Cookie 管理器里，同一个 [name]（如 STOKEN）会在多个域
 * （passport.baidu.com、.baidu.com、pan.baidu.com）或多次登录轮次下各存一份，
 * 值互不相同。把它们全部拼进同一个 Cookie 头会让百度服务端判定鉴权失败
 * （api/list 等返回 errno=-6，见 issue #94 的实测对照）。
 */
internal fun mergeCookiesByName(pairs: List<Pair<String, String>>): List<Pair<String, String>> {
    val merged = LinkedHashMap<String, String>()
    for ((name, value) in pairs) {
        merged[name] = value
    }
    return merged.map { (name, value) -> name to value }
}
