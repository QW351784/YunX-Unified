/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * HLS 请求来源与请求头策略：每个 playlist / 重定向 / map / 分片请求都必须过这里：
 * - 只允许 HTTPS；
 * - 跨源请求剥离 Cookie / Authorization / Referer / Origin / Proxy-Authorization（凭证不外泄）。
 */
object HlsRequestPolicy {
    private val sensitiveHeaders = setOf(
        "authorization", "cookie", "origin", "proxy-authorization", "referer",
    )

    fun initialUrl(url: String): HttpUrl? = url.toHttpUrlOrNull()?.takeIf { it.isHttps }

    fun resolve(base: HttpUrl, candidate: String): HttpUrl? = base.resolve(candidate)?.takeIf { it.isHttps }

    fun sameOrigin(left: HttpUrl, right: HttpUrl): Boolean =
        left.scheme == right.scheme && left.host == right.host && left.port == right.port

    fun headersFor(target: HttpUrl, credentialOrigin: HttpUrl, headers: Map<String, String>): Map<String, String> {
        if (sameOrigin(target, credentialOrigin)) return headers
        return headers.filterKeys { it.lowercase() !in sensitiveHeaders }
    }
}
