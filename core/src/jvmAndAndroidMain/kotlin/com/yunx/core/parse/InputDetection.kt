/*
 * YunX (云析) - Unified shared core, stream 1 (parse/account).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.parse

import com.yunx.core.api.DirectDownloadLink
import com.yunx.core.legacy.data.network.C139KoulingParser
import com.yunx.core.legacy.data.network.ShareLinkParser
import com.yunx.core.legacy.data.network.SharePlatform
import com.yunx.core.legacy.data.network.StarSeaApi
import com.yunx.core.legacy.data.network.XunleiKouling
import com.yunx.core.legacy.data.network.video.VideoLinkParser
import com.yunx.core.legacy.data.network.video.VideoPlatform
import java.net.URLDecoder

/** 10 个网盘平台（GitHub 由桌面端流 2 负责，不在此枚举内）。 */
enum class CloudPlatform(val key: String) {
    QUARK("quark"), UC("uc"), XUNLEI("xunlei"), BAIDU("baidu"), C139("c139"),
    PAN123("pan123"), PAN115("pan115"), GUANGYA("guangya"), ILANZOU("ilanzou"), LANZOU("lanzou");

    companion object {
        fun fromLegacy(platform: SharePlatform): CloudPlatform? = when (platform) {
            SharePlatform.QUARK -> QUARK
            SharePlatform.UC -> UC
            SharePlatform.XUNLEI -> XUNLEI
            SharePlatform.BAIDU -> BAIDU
            SharePlatform.C139 -> C139
            SharePlatform.PAN123 -> PAN123
            SharePlatform.PAN115 -> PAN115
            SharePlatform.GUANGYA -> GUANGYA
            SharePlatform.ILANZOU -> ILANZOU
            SharePlatform.LANZOU -> LANZOU
            else -> null // GITHUB: owned by stream 2
        }

        fun fromKey(key: String): CloudPlatform? =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) || it.name.equals(key, ignoreCase = true) }
    }
}

/** 8 个视频/内容平台（含微信公众平台）。 */
enum class VideoSite(val key: String) {
    DOUYIN("douyin"), XHS("xhs"), KUAISHOU("kuaishou"), WEIBO("weibo"),
    ACFUN("acfun"), BILIBILI("bilibili"), PIXIV("pixiv"), WECHAT_MP("wechat_mp");

    companion object {
        fun fromLegacy(platform: VideoPlatform): VideoSite = when (platform) {
            VideoPlatform.DOUYIN -> DOUYIN
            VideoPlatform.XHS -> XHS
            VideoPlatform.KUAISHOU -> KUAISHOU
            VideoPlatform.WEIBO -> WEIBO
            VideoPlatform.ACFUN -> ACFUN
            VideoPlatform.BILIBILI -> BILIBILI
            VideoPlatform.PIXIV -> PIXIV
            VideoPlatform.WECHAT_MP -> WECHAT_MP
        }

        fun fromKey(key: String): VideoSite? =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) || it.name.equals(key, ignoreCase = true) }
    }
}

/** 输入识别结果：统一解析入口只负责分类，不做网络请求。 */
sealed interface DetectedInput {
    val rawText: String

    data class CloudShare(
        val platform: CloudPlatform,
        val shareId: String,
        val pwd: String? = null,
        val url: String,
        override val rawText: String,
    ) : DetectedInput

    data class Video(
        val site: VideoSite,
        val kind: String,
        val id: String,
        val url: String,
        val isShortLink: Boolean,
        override val rawText: String,
    ) : DetectedInput

    data class C139Kouling(
        val code: String,
        val codeType: Int,
        val password: String = "",
        override val rawText: String,
    ) : DetectedInput

    data class XunleiKouling(val keyword: String, override val rawText: String) : DetectedInput

    /** 中文口令（夸克/UC，经星海口令接口换真链）。 */
    data class StarSeaCommand(override val rawText: String) : DetectedInput

    /** 已可直接交给下载器的 http(s) 直链（含用户粘贴的网盘/文件直链）。 */
    data class DirectUrl(
        val url: String,
        val fileName: String,
        val mime: String? = null,
        override val rawText: String,
    ) : DetectedInput

    data class Unrecognized(override val rawText: String) : DetectedInput
}

object LinkInputDetector {
    private val urlRegex = Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE)
    private val trailing = "。，,；;)]}\"'、！？…".toSet()

    /**
     * 识别顺序：139 口令 → 视频 → 网盘分享 → 迅雷口令 → 星海中文口令 → 普通直链。
     * 纯逻辑、不联网，可在 UI 输入防抖和单元测试里安全调用。
     */
    fun detect(raw: String): DetectedInput {
        val text = raw.trim()
        if (text.isEmpty()) return DetectedInput.Unrecognized(text)

        C139KoulingParser.parse(text)?.let {
            return DetectedInput.C139Kouling(it.code, it.codeType, it.password, text)
        }
        VideoLinkParser.parse(text)?.let {
            return DetectedInput.Video(
                site = VideoSite.fromLegacy(it.platform),
                kind = it.kind,
                id = it.id,
                url = it.url,
                isShortLink = it.isShortLink,
                rawText = text,
            )
        }
        ShareLinkParser.parse(text)?.let {
            val platform = CloudPlatform.fromLegacy(it.platform) ?: return@let
            val url = extractFirstUrl(text) ?: text
            return DetectedInput.CloudShare(platform, it.shareId, it.pwd, url, text)
        }
        if (XunleiKouling.looksLikeKouling(text)) {
            return DetectedInput.XunleiKouling(XunleiKouling.normalize(text), text)
        }
        if (StarSeaApi.looksLikeCommand(text)) {
            return DetectedInput.StarSeaCommand(text)
        }
        extractFirstUrl(text)?.let { url ->
            val fileName = fileNameFromUrl(url)
            return DetectedInput.DirectUrl(url, fileName, mimeFromName(fileName), text)
        }
        return DetectedInput.Unrecognized(text)
    }

    /** 从整段分享文案里取首个 http(s) 链接并去掉尾部标点。 */
    fun extractFirstUrl(text: String): String? {
        val raw = urlRegex.find(text)?.value ?: return null
        return raw.trimEnd { it in trailing }
    }

    /** 把普通 http(s) 直链包装为统一下载契约；不访问网络、不伪造文件大小。 */
    fun directUrlToLink(input: DetectedInput.DirectUrl, sourceKind: String = "http"): DirectDownloadLink {
        val host = runCatching { java.net.URI(input.url).host }.getOrNull().orEmpty()
        return DirectDownloadLink(
            url = input.url,
            fileName = input.fileName,
            mime = input.mime,
            platform = host.ifBlank { "http" },
            sourceKind = sourceKind,
        )
    }

    private fun fileNameFromUrl(url: String): String {
        val path = runCatching { java.net.URI(url).rawPath }.getOrNull().orEmpty()
        val last = path.substringAfterLast('/', "").trim()
        val decoded = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
            .ifBlank { "download.bin" }
        return decoded.replace(Regex("""[\\/:*?"<>|]"""), "_").take(180)
    }

    private fun mimeFromName(name: String): String? =
        runCatching { java.net.URLConnection.guessContentTypeFromName(name) }.getOrNull()
}
