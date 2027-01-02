/*
 * YunX (云析) - Unified shared core, stream 1 (video parsing).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.parse

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.AccountStore
import com.yunx.core.api.DirectDownloadLink
import com.yunx.core.legacy.data.download.MediaNaming
import com.yunx.core.legacy.data.network.video.DetectedVideoLink
import com.yunx.core.legacy.data.network.video.VideoHttp
import com.yunx.core.legacy.data.network.video.VideoLinkParser
import com.yunx.core.legacy.data.network.video.VideoMedia
import com.yunx.core.legacy.data.network.video.VideoMediaKind
import com.yunx.core.legacy.data.network.video.VideoParseException
import com.yunx.core.legacy.data.network.video.VideoParseResult
import com.yunx.core.legacy.data.network.video.VideoParsers
import com.yunx.core.legacy.data.network.video.VideoPlatform
import java.util.Locale

data class VideoMediaInfo(
    val url: String,
    val kind: String, // video / image / audio
    val fileName: String = "",
    val size: Long = -1,
    val isHls: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val quality: String = "",
    val audioUrl: String = "",
    val audioHeaders: Map<String, String> = emptyMap(),
    val motionUrl: String = "",
)

data class VideoParseOutput(
    val site: VideoSite,
    val title: String,
    val author: String = "",
    val authorId: String = "",
    val avatar: String = "",
    val cover: String = "",
    val text: String = "",
    val timestampSeconds: Long = 0L,
    val url: String = "",
    val medias: List<VideoMediaInfo> = emptyList(),
    val notice: String = "",
) {
    val videoCount: Int get() = medias.count { it.kind == "video" }
    val imageCount: Int get() = medias.count { it.kind == "image" }
    val audioCount: Int get() = medias.count { it.kind == "audio" }

    /**
     * 转换为下载层契约。DASH 音轨 / Live Photo 动图地址作为 metadata 传给流 4；
     * 带 Cookie / Referer 的 headers 只交给下载器，不写入日志或历史。
     */
    fun toDownloadLinks(): List<DirectDownloadLink> = medias.map { m ->
        val ext = m.fileName.substringAfterLast('.', "")
        val mime = when {
            ext.isNotBlank() -> runCatching { java.net.URLConnection.guessContentTypeFromName(m.fileName) }.getOrNull()
            m.kind == "image" -> "image/jpeg"
            m.kind == "audio" -> "audio/mp4"
            m.isHls -> "application/vnd.apple.mpegurl"
            else -> "video/mp4"
        }
        DirectDownloadLink(
            url = m.url,
            headers = m.headers,
            fileName = m.fileName.ifBlank { title.ifBlank { "video" } },
            sizeBytes = m.size,
            mime = mime,
            platform = site.key,
            sourceKind = "video",
            previewUrl = cover.ifBlank { null },
            metadata = buildMap {
                put("video.kind", m.kind)
                if (m.quality.isNotBlank()) put("video.quality", m.quality)
                if (m.isHls) put("video.isHls", "true")
                if (m.audioUrl.isNotBlank()) put("video.audioUrl", m.audioUrl)
                if (m.motionUrl.isNotBlank()) put("video.motionUrl", m.motionUrl)
                put("video.title", title)
                put("video.author", author)
                put("video.authorId", authorId)
            },
        )
    }
}

fun interface VideoCookieProvider {
    suspend fun cookie(site: VideoSite): String
}

/**
 * 视频解析服务：识别 → 展开短链 → 取 Cookie → 平台解析器 → 可选详细命名。
 * 解析器沿用 AGPL-3.0 的 YunX 原实现（8 平台，含微信公众平台）；本类不访问 UI、不写历史。
 */
class VideoParseService(
    private val accountStore: AccountStore? = null,
    private val cookieProvider: VideoCookieProvider = VideoCookieProvider { site ->
        // 视频平台账号按旧备份格式存为 `video:<SITE>`（如 video:BILIBILI），取主账号 Cookie
        accountStore?.primary(AccountRecord.videoPlatform(site.name))?.cookie.orEmpty()
    },
    private val clientProvider: () -> okhttp3.OkHttpClient = { com.yunx.core.legacy.data.network.HttpClients.apiClient() },
    @Volatile var detailedNaming: Boolean = false,
) {
    /** 识别不到视频链接返回 success(null)，由调用方回退到网盘/直链解析。 */
    suspend fun parseText(text: String, cookieOverride: String? = null): Result<VideoParseOutput?> {
        val detected = VideoLinkParser.parse(text) ?: return Result.success(null)
        return parseLegacy(detected, cookieOverride).map { it }
    }

    suspend fun parse(input: DetectedInput.Video, cookieOverride: String? = null): Result<VideoParseOutput> {
        val legacyPlatform = legacyPlatform(input.site)
        val detected = DetectedVideoLink(
            platform = legacyPlatform,
            kind = input.kind,
            id = input.id,
            url = input.url,
            isShortLink = input.isShortLink,
        )
        return parseLegacy(detected, cookieOverride)
    }

    private suspend fun parseLegacy(link: DetectedVideoLink, cookieOverride: String?): Result<VideoParseOutput> =
        runCatching {
            val resolved = if (link.isShortLink) expandShortLink(link) else link
            val parser = VideoParsers.of(resolved.platform)
                ?: throw UnsupportedOperationException("video platform unsupported: ${resolved.platform.name}")
            val cookie = cookieOverride ?: cookieProvider.cookie(VideoSite.fromLegacy(resolved.platform))
            val parsed = parser.parse(resolved, cookie).withSecureMediaUrls()
            val named = if (detailedNaming) MediaNaming.detailed(parsed) else parsed
            toOutput(named)
        }

    private suspend fun expandShortLink(link: DetectedVideoLink): DetectedVideoLink {
        var current = link
        repeat(5) {
            val ua = when (current.platform) {
                VideoPlatform.DOUYIN, VideoPlatform.KUAISHOU -> VideoHttp.UA_IPHONE
                else -> VideoHttp.UA_CHROME
            }
            val next = VideoHttp.expandRedirect(
                url = current.url,
                headers = mapOf("User-Agent" to ua),
                clientProvider = clientProvider,
            ) ?: return current
            val reidentified = VideoLinkParser.parse(next) ?: return current.copy(url = next)
            if (!reidentified.isShortLink) return reidentified
            current = reidentified
        }
        return current
    }

    private fun VideoParseResult.withSecureMediaUrls(): VideoParseResult = copy(
        medias = medias.map {
            it.copy(url = VideoHttp.secureUrl(it.url), audioUrl = VideoHttp.secureUrl(it.audioUrl))
        }
    )

    private fun toOutput(result: VideoParseResult): VideoParseOutput = VideoParseOutput(
        site = VideoSite.fromLegacy(result.platform),
        title = result.title,
        author = result.author,
        authorId = result.authorId,
        avatar = result.avatar,
        cover = result.cover,
        text = result.text,
        timestampSeconds = result.timestampSeconds,
        url = result.url,
        medias = result.medias.map { it.toInfo() },
        notice = result.notice,
    )

    private fun VideoMedia.toInfo(): VideoMediaInfo = VideoMediaInfo(
        url = url,
        kind = when (kind) {
            VideoMediaKind.VIDEO -> "video"
            VideoMediaKind.IMAGE -> "image"
            VideoMediaKind.AUDIO -> "audio"
        },
        fileName = fileName,
        size = size,
        isHls = isHls,
        headers = headers,
        quality = quality,
        audioUrl = audioUrl,
        audioHeaders = audioHeaders,
        motionUrl = motionUrl,
    )

    companion object {
        fun legacyPlatform(site: VideoSite): VideoPlatform = when (site) {
            VideoSite.DOUYIN -> VideoPlatform.DOUYIN
            VideoSite.XHS -> VideoPlatform.XHS
            VideoSite.KUAISHOU -> VideoPlatform.KUAISHOU
            VideoSite.WEIBO -> VideoPlatform.WEIBO
            VideoSite.ACFUN -> VideoPlatform.ACFUN
            VideoSite.BILIBILI -> VideoPlatform.BILIBILI
            VideoSite.PIXIV -> VideoPlatform.PIXIV
            VideoSite.WECHAT_MP -> VideoPlatform.WECHAT_MP
        }

        fun platformDisplayName(site: VideoSite): String = legacyPlatform(site).displayName
    }
}
