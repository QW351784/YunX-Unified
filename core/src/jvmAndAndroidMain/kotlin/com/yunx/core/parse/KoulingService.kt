/*
 * YunX (云析) - Unified shared core, stream 1 (kouling resolution).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.parse

import com.yunx.core.account.AccountStore
import com.yunx.core.account.InMemoryAccountStore
import com.yunx.core.legacy.data.network.C139Api
import com.yunx.core.legacy.data.network.C139Kouling
import com.yunx.core.legacy.data.network.StarSeaApi
import com.yunx.core.legacy.data.network.XunleiApi

data class ResolvedKouling(
    val shareUrl: String,
    val platform: CloudPlatform,
    val title: String = "",
    val password: String = "",
)

/**
 * 口令解析服务：
 * - 139 口令：C139Api 两段 XML 加密查询；
 * - 迅雷中文口令：XunleiApi.parseKouling；
 * - 星海口令（夸克/UC 中文口令）：StarSeaApi.resolveToShareLink。
 *
 * 返回真实分享链接，调用方可重新用 [LinkInputDetector.detect] 识别后交给 [ShareResolutionService]。
 */
class KoulingService(private val accountStore: AccountStore = InMemoryAccountStore()) {
    private val xunleiApi by lazy { XunleiApi() }
    private val c139Api by lazy { C139Api() }

    suspend fun resolveXunlei(input: DetectedInput.XunleiKouling): Result<ResolvedKouling> = runCatching {
        val url = xunleiApi.parseKouling(input.keyword)
        val parsed = LinkInputDetector.detect(url) as? DetectedInput.CloudShare
            ?: throw IllegalStateException("迅雷口令返回了无法识别的分享链接")
        ResolvedKouling(url, parsed.platform, password = parsed.pwd.orEmpty())
    }

    suspend fun resolveC139(
        input: DetectedInput.C139Kouling,
        authorization: String? = null,
    ): Result<ResolvedKouling> = runCatching {
        val account = accountStore.primary(CloudPlatform.C139.key)
        val auth = authorization?.takeIf { it.isNotBlank() }
            ?: account?.credentials?.get("authorization").orEmpty().takeIf { it.isNotBlank() }
        val resolved = c139Api.resolveKouling(
            command = C139Kouling(input.code, input.codeType, input.password),
            cookie = account?.cookie.orEmpty(),
            authorization = auth,
        )
        ResolvedKouling(
            shareUrl = resolved.shareUrl,
            platform = CloudPlatform.C139,
            title = resolved.title,
            password = resolved.password,
        )
    }

    suspend fun resolveStarSea(input: DetectedInput.StarSeaCommand): Result<ResolvedKouling> =
        StarSeaApi.resolve(input.rawText).map { out ->
            val platform = if (out.platform.equals("uc", ignoreCase = true)) CloudPlatform.UC else CloudPlatform.QUARK
            ResolvedKouling(
                shareUrl = StarSeaApi.shareLinkFor(out.platform, out.pwdId),
                platform = platform,
            )
        }
}

/** 把任意口令输入解析为真实分享链接；非口令输入返回 null。 */
suspend fun KoulingService.resolve(input: DetectedInput): Result<ResolvedKouling>? = when (input) {
    is DetectedInput.C139Kouling -> resolveC139(input)
    is DetectedInput.XunleiKouling -> resolveXunlei(input)
    is DetectedInput.StarSeaCommand -> resolveStarSea(input)
    else -> null
}
