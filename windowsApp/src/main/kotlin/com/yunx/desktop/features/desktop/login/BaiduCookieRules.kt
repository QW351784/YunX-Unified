// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 来源：references/YunX-Desktop data/network/BaiduConstants.kt 的 Cookie 规则部分（04bdd5c）。
// AI-2 接缝：百度 Cookie 清洗/登录态判定归 AI-1（parse 域），JCEF 登录容器不跨包依赖，
//           这里按原语义内置一份默认实现，并留 [impl] 注入口；
//           合并时 MainAgent 可把 impl 绑到 AI-1 BaiduConstants 的适配器，消除重复。
package com.yunx.desktop.features.desktop.login

/**
 * 百度登录 Cookie 规则（JCEF 登录容器与浏览器导入共用）。
 *
 * 关键语义（与上游一致，勿改）：
 * - 清洗：丢空项/裸值/undefined/null/控制字符，同名取首次出现，按名排序保证采样稳定；
 * - 提取：必须先从 Pan 域拿 STOKEN（Passport 域同名 STOKEN 不能用于个人盘接口）；
 * - 完整登录态 = BDUSS + STOKEN 同时存在（只有 BDUSS 时个人盘接口 errno=-6）。
 */
object BaiduCookieRules {

    interface Api {
        fun sanitizeCookie(cookie: String?): String
        fun extractCookies(getCookie: (String) -> String?): String
        fun isCompleteLoginCookie(cookie: String?): Boolean
    }

    /** 合并时可绑 AI-1 BaiduConstants 适配器；默认用内置实现 */
    @Volatile
    var impl: Api = DefaultImpl

    fun sanitizeCookie(cookie: String?): String = impl.sanitizeCookie(cookie)
    fun extractCookies(getCookie: (String) -> String?): String = impl.extractCookies(getCookie)
    fun isCompleteLoginCookie(cookie: String?): Boolean = impl.isCompleteLoginCookie(cookie)

    private object DefaultImpl : Api {
        private const val COOKIE_DOMAIN = "https://pan.baidu.com"
        private const val ROOT_COOKIE_DOMAIN = "https://baidu.com"
        private const val COOKIE_BDUSS = "BDUSS"
        private const val COOKIE_STOKEN = "STOKEN"

        override fun sanitizeCookie(cookie: String?): String {
            if (cookie.isNullOrBlank()) return ""
            val trimmed = cookie.trim()
            // 允许用户从抓包工具直接复制「Cookie: ...」整行
            val body = if (trimmed.startsWith("Cookie:", ignoreCase = true)) {
                trimmed.substring("Cookie:".length).trimStart()
            } else {
                trimmed
            }
            val entries = linkedMapOf<String, String>()
            for (raw in body.split(';', '\r', '\n')) {
                val part = raw.trim()
                val equals = part.indexOf('=')
                if (equals <= 0) continue
                val name = part.substring(0, equals).trim()
                val value = part.substring(equals + 1).trim()
                if (!validCookieName(name) || !validCookieValue(value)) continue
                entries.putIfAbsent(name, value)
            }
            // 按名字排序，保证同一组 Cookie 每次采样得到完全相同的字符串（自动检测靠它判断「连续稳定」）
            return entries.entries
                .sortedBy { it.key }
                .joinToString("; ") { "${it.key}=${it.value}" }
        }

        override fun extractCookies(getCookie: (String) -> String?): String {
            val pan = sanitizeCookie(getCookie(COOKIE_DOMAIN))
            if (cookieValue(pan, COOKIE_STOKEN) == null) return pan
            val root = sanitizeCookie(getCookie(ROOT_COOKIE_DOMAIN))
            return sanitizeCookie("$pan; $root")
        }

        override fun isCompleteLoginCookie(cookie: String?): Boolean {
            val cleaned = sanitizeCookie(cookie)
            return cookieValue(cleaned, COOKIE_BDUSS) != null &&
                cookieValue(cleaned, COOKIE_STOKEN) != null
        }

        private fun cookieValue(cookie: String, name: String): String? =
            cookie.split(';')
                .asSequence()
                .map { it.trim() }
                .firstOrNull { it.startsWith("$name=") }
                ?.substringAfter('=')
                ?.takeIf { it.isNotBlank() }

        private fun validCookieName(name: String): Boolean =
            name.isNotEmpty() && name.all { ch ->
                ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
                    ch in "!#$%&'*+-.^_`|~"
            }

        private fun validCookieValue(value: String): Boolean =
            value.isNotEmpty() &&
                !value.equals("undefined", ignoreCase = true) &&
                !value.equals("null", ignoreCase = true) &&
                value.none { it.code < 0x20 || it.code == 0x7f }
    }
}
