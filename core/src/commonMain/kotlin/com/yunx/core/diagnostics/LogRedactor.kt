// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 日志脱敏（六模块共用）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../util/LogRedactor.kt、references/YunX/.../util/LogRedactor.kt
// references/YunX-Desktop/.../test/.../LogRedactorTest.kt（上游 #331 Authorization: Bearer 口径）
package com.yunx.core.diagnostics

/** 凭证/Token/快照一律不落日志；URL 只保留 scheme://host[:port]。 */
object LogRedactor {
    private val absoluteUrl = Regex("""(?:https?|baidu-p2p)://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    // 组 3 允许 "Bearer xxx" / "Basic xxx"：只打码方案会把真正凭证留在导出日志里（上游 #331）
    private val secretAssignment = Regex(
        """(?i)\b(cookie|authorization|access[_-]?token|refresh[_-]?token|captcha[_-]?token|bduss|stoken|__puus|__pus|rmkey|signature|psign|sign[_-]?key|uinfo|sign|snapshot|password|passwd|secret|client_secret|api_key|apikey|jwt)\b(\s*[=:]\s*)((?:(?:bearer|basic|token)\s+)?[^\s,;]+)"""
    )

    fun url(value: Any?): String {
        val raw = value?.toString()?.takeIf { it.isNotBlank() } ?: return "<none>"
        // P2P 快照包含身份、密钥与带签名 CDN 地址，不能写入日志。
        if (raw.startsWith("baidu-p2p://", ignoreCase = true)) return "baidu-p2p://<redacted>"
        val idx = raw.indexOf("://")
        if (idx <= 0) return "<relative-url>"
        val scheme = raw.substring(0, idx).lowercase()
        if (scheme != "http" && scheme != "https") return "<invalid-url>"
        val authority = raw.substring(idx + 3).substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isEmpty()) return "<$scheme-url>"
        val hostPort = authority.substringAfterLast('@') // 去掉 user:pass@
        val host = hostPort.substringBefore(':')
        if (host.isEmpty()) return "<$scheme-url>"
        val port = hostPort.substringAfter(':', "")
        val defaultPort = (scheme == "https" && port == "443") || (scheme == "http" && port == "80")
        val suffix = if (port.isNotEmpty() && port.all(Char::isDigit) && !defaultPort) ":$port" else ""
        return "$scheme://$host$suffix"
    }

    fun line(value: String): String {
        val withoutUrls = absoluteUrl.replace(value) { match -> url(match.value) }
        return secretAssignment.replace(withoutUrls) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}<redacted>"
        }
    }

    /** 单行化 + 限长，避免一条日志塞进整页响应体。 */
    fun oneLine(text: String, limit: Int = 1500): String = text.replace('\n', ' ').replace('\r', ' ').take(limit)
}
