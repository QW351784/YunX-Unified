// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 移植自 references/YunX-Desktop@04bdd5c（AGPL-3.0，上游版权保留）——AI-2 统一工程适配。
package com.yunx.desktop.features.desktop.preview

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Origin and header policy for every playlist, redirect, map and segment request. */
internal object HlsRequestPolicy {
    private val sensitiveHeaders = setOf(
        "authorization", "cookie", "origin", "proxy-authorization", "referer"
    )

    fun initialUrl(url: String): HttpUrl? =
        url.toHttpUrlOrNull()?.takeIf { it.isHttps }

    fun resolve(base: HttpUrl, candidate: String): HttpUrl? =
        base.resolve(candidate)?.takeIf { it.isHttps }

    fun headersFor(
        target: HttpUrl,
        credentialOrigin: HttpUrl,
        headers: Map<String, String>
    ): Map<String, String> {
        if (sameOrigin(target, credentialOrigin)) return headers
        return headers.filterKeys { it.lowercase() !in sensitiveHeaders }
    }

    fun sameOrigin(left: HttpUrl, right: HttpUrl): Boolean =
        left.scheme == right.scheme && left.host == right.host && left.port == right.port
}
