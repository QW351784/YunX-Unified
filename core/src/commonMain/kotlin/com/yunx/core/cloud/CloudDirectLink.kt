// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 个人网盘取直链：产出冻结契约 DirectDownloadLink，交给 AI-4 下载；headers 只进下载器。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: docs/公共接口契约与工程结构.md §1.2/1.3 (DirectDownloadLink / DownloadRequest)
// references/YunX-Desktop/.../ui/viewmodel/BaiduCloudDownloadHeadersTest.kt (Baidu 取链需带 UA/Cookie)
package com.yunx.core.cloud

/** 取链请求：headers 里可能含 Cookie/Authorization/Referer，绝不能进入日志或历史。 */
data class CloudLinkRequest(
    val platform: CloudPlatform,
    val file: CloudFileEntry,
    val url: String,
    val fallbackUrls: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
    val previewUrl: String? = null,
)

/** 日志/诊断/历史里唯一允许出现的安全摘要：不含 URL 查询串与任何凭证。 */
data class CloudLinkDigest(val platform: String, val fileName: String, val sizeBytes: Long, val headerNames: List<String>)

/** 百度等特殊平台的固定请求头；只在这里定义，避免每个 ViewModel 各写一份。 */
object CloudLinkHeaders {
    const val BAIDU_UA = "netdisk;P2SP;2.2.60.26"
    fun defaults(platform: CloudPlatform): Map<String, String> = when (platform) {
        CloudPlatform.BAIDU -> mapOf("User-Agent" to BAIDU_UA)
        else -> emptyMap()
    }
}

object CloudDirectLink {
    /** 构造冻结契约直链，sourceKind 固定 cloud（分享/视频/github 等由 AI-1/AI-2 产出）。 */
    fun build(request: CloudLinkRequest): com.yunx.core.api.DirectDownloadLink {
        val set = CloudCapabilities.of(request.platform)
        if (!set.cloud) throw CloudException("该平台暂不支持个人网盘取直链")
        require(!request.file.isDir) { "文件夹不能取直链" }
        require(request.url.isNotBlank()) { "直链地址不能为空" }
        return com.yunx.core.api.DirectDownloadLink(
            url = request.url,
            fallbackUrls = request.fallbackUrls,
            headers = CloudLinkHeaders.defaults(request.platform) + request.headers,
            fileName = request.file.name,
            sizeBytes = request.file.size,
            mime = request.file.mime,
            platform = request.platform.key,
            sourceKind = "cloud",
            previewUrl = request.previewUrl,
        )
    }

    /** AI-4 的 DownloadRequest 由 links 组出；这里只给单文件入口，多源由下载侧补齐。 */
    fun toDownloadRequest(link: com.yunx.core.api.DirectDownloadLink, saveDir: String? = null) =
        com.yunx.core.api.DownloadRequest(links = listOf(link), platform = link.platform, saveDir = saveDir)

    /** 只保留非敏感元信息；用于 DiagnosticLog.event 与 UI 展示。 */
    fun digest(request: CloudLinkRequest): CloudLinkDigest = CloudLinkDigest(
        platform = request.platform.key,
        fileName = request.file.name,
        sizeBytes = request.file.size,
        headerNames = (CloudLinkHeaders.defaults(request.platform) + request.headers).keys.sorted(),
    )

    /** 诊断文本：只有头名，没有头值、没有 URL。 */
    fun safeLogText(request: CloudLinkRequest): String {
        val d = digest(request)
        return "cloud.link platform=${d.platform} size=${d.sizeBytes} headers=[${d.headerNames.joinToString(",")}]"
    }
}
