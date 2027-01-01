/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import com.yunx.core.api.DashTracks
import com.yunx.core.api.DirectDownloadLink
import com.yunx.core.api.DownloadRequest
import java.util.concurrent.atomic.AtomicLong

/**
 * 直链下载管线：把第 1/3 项产出的 `DirectDownloadLink` / `DownloadRequest`（或用户粘贴的 http(s) 直链）
 * 转成可执行的 [DownloadTask]。
 *
 * 规则：
 * - 文件名：override > 详细命名上下文（标题[_清晰度][_序号]）> 链接自带名 > URL 末段；
 *   统一过 [DownloadPathPolicy.sanitizeName]，`audioOnly` 改 `.m4a`；
 * - 请求头/Referer/Cookie 只拷进任务，不写日志；
 * - C2 单文件多源分片（`multiSourceEnabled`，调用方已二次确认）：`links[1..]` 进入 `mirrors` 轮转分片；
 *   未开启时 `links[1..]` 的 url 只作为 `fallbackUrls` 回退源；
 * - C1 多账号下载（`multiAccountEnabled`，调用方已二次确认）：每个带独立 `metadata["accountId"]`
 *   的链接生成一个任务（Batch 模式），否则合并为单任务；
 * - DASH：默认 MERGE_ONLY（视频主链 + 音频轨）；`metadata["dashMode"]` 可指定
 *   `audioOnly` / `videoOnly` / `separate`；
 * - Live Photo：`motionUrl` 进入任务 `kind="motion"`。
 */
object DirectLinkPipeline {

    private val seq = AtomicLong(System.currentTimeMillis() * 1000)

    private val DIRECT_HOST_PLATFORMS: List<Pair<String, String>> = listOf(
        "github.com" to "github",
        "githubusercontent.com" to "github",
        "pan.quark.cn" to "quark",
        "quark.cn" to "quark",
        "drive.uc.cn" to "uc",
        "pan.baidu.com" to "baidu",
        "pan.xunlei.com" to "xunlei",
        "115.com" to "115",
        "123pan.com" to "123",
        "123684.com" to "123",
        "caiyun.139.com" to "139",
        "lanzou" to "lanzou",
    )

    fun nextTaskId(): Long = seq.incrementAndGet()

    /** 识别粘贴的直链平台（http/https 通用直链），供 UI 展示/平台线程数匹配。 */
    fun platformOf(url: String): String {
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase().orEmpty()
        DIRECT_HOST_PLATFORMS.firstOrNull { host.contains(it.first) }?.let { return it.second }
        return "http"
    }

    /**
     * 用户粘贴的 http(s) 文件直链 → DirectDownloadLink：
     * 文件名先从 URL 路径取（去查询串），必要时由探测阶段补 Content-Disposition。
     */
    fun fromPastedLink(rawText: String, fileNameOverride: String? = null): DirectDownloadLink {
        val url = rawText.trim()
        require(url.startsWith("http://", true) || url.startsWith("https://", true)) { "仅支持 http(s) 直链" }
        val fromUrl = HttpRangePolicy.fileNameFromUrl(url) ?: "download.bin"
        val name = DownloadPathPolicy.sanitizeName(fileNameOverride ?: fromUrl)
        return DirectDownloadLink(
            url = url,
            fileName = name,
            platform = platformOf(url),
            sourceKind = "http",
        )
    }

    /** 详细命名：`标题[_清晰度][_作者][_序号].扩展名`（去掉非法字符；标题空回退文件名）。 */
    fun detailedName(baseName: String, ctx: com.yunx.core.api.VideoNamingContext): String {
        val title = DownloadPathPolicy.sanitizeName(ctx.title.trim()).takeIf { it.isNotBlank() && it != "download.bin" }
            ?: return baseName
        val ext = baseName.substringAfterLast('.', "").takeIf { it.isNotBlank() && baseName.contains('.') }
        val quality = ctx.quality?.trim()?.takeIf { it.isNotEmpty() }?.let { "_" + DownloadPathPolicy.sanitizeName(it) }.orEmpty()
        val author = ctx.author?.trim()?.takeIf { it.isNotEmpty() }?.let { "_" + DownloadPathPolicy.sanitizeName(it) }.orEmpty()
        val order = if ((ctx.total ?: 1) > 1 && ctx.index != null) "_${ctx.index + 1}" else ""
        val stem = title.substringBeforeLast('.').takeIf { baseName.contains('.') } ?: title
        return DownloadPathPolicy.sanitizeName("$stem$quality$author$order" + if (ext != null) ".$ext" else "")
    }

    /** 主任务文件名解析（也用于 DASH 分轨文件名）。 */
    fun resolveFileName(request: DownloadRequest, link: DirectDownloadLink): String {
        val base = request.fileNameOverride?.takeIf { it.isNotBlank() }
            ?: link.fileName.takeIf { it.isNotBlank() }
            ?: HttpRangePolicy.fileNameFromUrl(link.url)
            ?: "download.bin"
        var name = DownloadPathPolicy.sanitizeName(base)
        request.detailedNamingContext?.let { ctx ->
            if (ctx.title.isNotBlank()) name = detailedName(name, ctx)
        }
        if (request.audioOnly) name = withExtension(name, "m4a")
        return name
    }

    fun withExtension(name: String, ext: String): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        return "$stem.$ext"
    }

    /**
     * 把 [request] 转成任务列表（可能因 C1 多账号产生多个；默认 1 个）。
     * @param saveDir 全局下载目录（request.saveDir 优先）
     * @param settings 决定 C2 多源分片 / C1 多账号是否生效
     * @param confirmed 调用方已完成 C1/C2 的二次确认
     */
    fun buildTasks(
        request: DownloadRequest,
        settings: DownloadSettings,
        saveDir: String,
        confirmed: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ): List<DownloadTask> {
        require(request.links.isNotEmpty()) { "下载请求缺少直链" }
        val effectiveSaveDir = request.saveDir?.takeIf { it.isNotBlank() } ?: saveDir
        val accounts = request.links.map { it.metadata["accountId"].orEmpty() }.distinct()
        val c1 = confirmed && settings.multiAccountEnabled && accounts.size > 1 &&
            request.links.all { it.metadata["accountId"].orEmpty().isNotBlank() }
        if (c1) {
            return request.links.map { link ->
                val req = request.copy(links = listOf(link), fileNameOverride = uniqueAccountName(request, link))
                buildSingleTask(req, link, settings, effectiveSaveDir, confirmed = true, now = now)
            }
        }
        return listOf(buildSingleTask(request, request.links.first(), settings, effectiveSaveDir, confirmed, now, extraLinks = request.links.drop(1)))
    }

    private fun uniqueAccountName(request: DownloadRequest, link: DirectDownloadLink): String? {
        val account = link.metadata["accountId"].orEmpty().takeIf { it.isNotBlank() } ?: return request.fileNameOverride
        val base = request.fileNameOverride?.takeIf { it.isNotBlank() } ?: link.fileName
        val dot = base.lastIndexOf('.')
        val stem = if (dot > 0) base.substring(0, dot) else base
        val ext = if (dot > 0) base.substring(dot) else ""
        val safeAccount = DownloadPathPolicy.sanitizeName(account, "acc")
        return "$stem[$safeAccount]$ext"
    }

    private fun buildSingleTask(
        request: DownloadRequest,
        primary: DirectDownloadLink,
        settings: DownloadSettings,
        saveDir: String,
        confirmed: Boolean,
        now: Long,
        extraLinks: List<DirectDownloadLink> = emptyList(),
    ): DownloadTask {
        val allLinks = listOf(primary) + extraLinks
        val fileName = resolveFileName(request, primary)
        val c2 = confirmed && settings.multiSourceEnabled && allLinks.size > 1
        val mirrors = buildList {
            // C2：其它链接作为分片源（保留各自 headers）
            if (c2) allLinks.drop(1).forEach { link ->
                add(DownloadMirror(link.url, link.headers))
                link.fallbackUrls.forEach { add(DownloadMirror(it, link.headers)) }
            }
            // 无论是否 C2，主链的备用链都是回退源（顺序尝试/分片失败切换）
            primary.fallbackUrls.forEach { add(DownloadMirror(it, primary.headers)) }
            allLinks.drop(1).flatMap { it.fallbackUrls }.forEach { add(DownloadMirror(it, it.let { _ -> primary.headers })) }
        }.distinctBy { it.url }.filter { it.url != primary.url }
        val fallbackUrls = buildList {
            addAll(primary.fallbackUrls)
            if (!c2) extraLinks.forEach { l ->
                add(l.url); addAll(l.fallbackUrls)
            }
        }.distinct().filter { it != primary.url }

        // DASH 分轨
        val dash = request.dashTracks
        if (dash != null) {
            val mode = when (primary.metadata["dashMode"]?.lowercase()) {
                "audioonly", "audio_only", "audio" -> DashMergeMode.AUDIO_ONLY
                "videoonly", "video_only", "video" -> DashMergeMode.VIDEO_ONLY
                "separate" -> DashMergeMode.SEPARATE
                else -> if (request.audioOnly) DashMergeMode.AUDIO_ONLY else DashMergeMode.MERGE_ONLY
            }
            val audioUrl = dash.audioUrl
            val mainUrl = if (mode == DashMergeMode.AUDIO_ONLY && !audioUrl.isNullOrBlank()) audioUrl else dash.videoUrl
            val mainHeaders = if (mode == DashMergeMode.AUDIO_ONLY && !audioUrl.isNullOrBlank()) dash.audioHeaders else dash.videoHeaders
            val mainName = when (mode) {
                DashMergeMode.AUDIO_ONLY -> withExtension(fileName, "m4a")
                else -> fileName
            }
            return DownloadTask(
                id = nextTaskId(),
                url = mainUrl,
                fileName = mainName,
                saveDir = saveDir,
                platform = request.platform.ifBlank { primary.platform },
                sourceKind = primary.sourceKind,
                headers = mainHeaders,
                fallbackUrls = if (mainUrl == dash.videoUrl) fallbackUrls else emptyList(),
                mirrors = emptyList(),
                taskSaveDir = request.saveDir.orEmpty(),
                createdAt = now,
                updatedAt = now,
                kind = "dash",
                audioOnly = request.audioOnly || mode == DashMergeMode.AUDIO_ONLY,
                dashMode = mode,
                motionUrl = request.motionUrl,
                dashAudioUrl = if (mode == DashMergeMode.AUDIO_ONLY) null else audioUrl,
                dashAudioHeaders = dash.audioHeaders,
                sha256 = primary.metadata["sha256"].orEmpty(),
            )
        }

        // Live Photo
        if (!request.motionUrl.isNullOrBlank()) {
            return DownloadTask(
                id = nextTaskId(),
                url = primary.url,
                fileName = withExtension(fileName, "jpg").let { if (it.contains('.')) it else "$fileName.jpg" },
                saveDir = saveDir,
                platform = request.platform.ifBlank { primary.platform },
                sourceKind = primary.sourceKind,
                headers = primary.headers,
                fallbackUrls = fallbackUrls,
                mirrors = mirrors,
                taskSaveDir = request.saveDir.orEmpty(),
                createdAt = now,
                updatedAt = now,
                kind = "motion",
                motionUrl = request.motionUrl,
                audioOnly = request.audioOnly,
                sha256 = primary.metadata["sha256"].orEmpty(),
            )
        }

        // HLS
        val kind = when {
            primary.metadata["kind"] == "hls" || primary.url.contains(".m3u8", ignoreCase = true) -> "hls"
            request.audioOnly -> "audio"
            else -> "http"
        }
        return DownloadTask(
            id = nextTaskId(),
            url = primary.url,
            fileName = if (kind == "hls") withExtension(fileName, "ts") else fileName,
            saveDir = saveDir,
            platform = request.platform.ifBlank { primary.platform },
            sourceKind = primary.sourceKind,
            headers = primary.headers,
            fallbackUrls = fallbackUrls,
            mirrors = mirrors,
            taskSaveDir = request.saveDir.orEmpty(),
            createdAt = now,
            updatedAt = now,
            kind = kind,
            audioOnly = request.audioOnly,
            sha256 = primary.metadata["sha256"].orEmpty(),
        )
    }
}
