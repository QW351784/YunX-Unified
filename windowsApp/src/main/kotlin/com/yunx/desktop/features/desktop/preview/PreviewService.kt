// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：桌面预览服务门面 —— 供 AI-1（视频结果页预览）与 AI-3（个人网盘文件预览）调用。
// 分工边界：AI-2 提供 ffplay 边下边播 / JavaFX 兜底 / FFmpeg 引擎在线下载·更新·卸载 /
//           AcFun HLS TS→fMP4 边下边播 / B 站预览单文件兜底；
//           解析结果（VideoMedia）→ PreviewMedia 的映射由 AI-1 在结果页完成（字段一一对应）。
package com.yunx.desktop.features.desktop.preview

import com.yunx.core.api.DirectDownloadLink
import com.yunx.desktop.platform.prefs.SettingsBridge
import java.io.File

/**
 * 桌面预览统一入口（冻结给 AI-1 / AI-3 的接口）。
 *
 * 用法：
 * - 网盘文件预览（AI-3）：`PreviewService.fromDirectLink(link)` → `VideoPreviewOverlay(media, onDismiss)`；
 * - 视频预览（AI-1）：把 VideoMedia 逐字段映射为 PreviewMedia（或 [media] 便捷构造）→ 同上；
 * - 引擎管理入口（AI-4 引擎页复用）：[engineKind] / [downloadEngine] / [uninstallEngine]。
 *
 * 引擎选择（与设置键 ffmpegPreviewEngine 联动）：
 * - auto（默认）：能拿到 ffplay 就边下边播，否则回退内置 JavaFX（需先落盘）；
 * - javafx：始终内置 JavaFX；ffplay：强制 ffplay（缺失时 UI 提示下载引擎，见 EngineInstallPrompt）。
 */
object PreviewService {

    /** 由公共契约直链构造预览媒体（网盘文件预览入口，AI-3 用） */
    fun fromDirectLink(link: DirectDownloadLink): PreviewMedia = PreviewMedia(
        url = link.url,
        kind = kindOf(link.mime, link.fileName),
        fileName = link.fileName,
        size = link.sizeBytes,
        isHls = link.fileName.endsWith(".m3u8", ignoreCase = true) ||
            link.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
        headers = link.headers,
        previewUrl = link.previewUrl.orEmpty()
    )

    /** 便捷构造（AI-1 视频结果页用；字段语义与解析域 VideoMedia 一致） */
    fun media(
        url: String,
        kind: PreviewMediaKind = PreviewMediaKind.VIDEO,
        fileName: String = "",
        size: Long = -1L,
        isHls: Boolean = false,
        headers: Map<String, String> = emptyMap(),
        quality: String = "",
        audioUrl: String = "",
        audioHeaders: Map<String, String> = emptyMap(),
        motionUrl: String = "",
        previewUrl: String = ""
    ): PreviewMedia = PreviewMedia(
        url, kind, fileName, size, isHls, headers, quality, audioUrl, audioHeaders, motionUrl, previewUrl
    )

    /** 当前生效的预览引擎（auto 已按 ffplay 可用性解析为 ffplay/javafx） */
    fun engineKind(): String = when (SettingsBridge.previewEngine) {
        SettingsBridge.PREVIEW_JAVA_FX -> SettingsBridge.PREVIEW_JAVA_FX
        SettingsBridge.PREVIEW_FFPLAY -> SettingsBridge.PREVIEW_FFPLAY
        else -> if (ffplayAvailable()) SettingsBridge.PREVIEW_FFPLAY else SettingsBridge.PREVIEW_JAVA_FX
    }

    /** ffplay 是否可用（私有安装或 PATH 中） */
    fun ffplayAvailable(): Boolean = FfplayManager.locate() != null

    /** ffplay 路径（诊断/引擎页展示用） */
    fun ffplayPath(): String? = FfplayManager.currentPath()

    /** 是否已有私有安装的引擎（卸载按钮可用性） */
    fun hasPrivateInstall(): Boolean = FfplayManager.hasPrivateInstall()

    /**
     * 在线下载 FFmpeg 引擎（私有目录，不改 PATH；镜像走 GitHubMirror）。
     * 进度回调 (已下载字节, 总字节)；总字节未知时为 -1。
     */
    suspend fun downloadEngine(onProgress: (Long, Long) -> Unit = { _, _ -> }): Result<File> =
        FfplayManager.download(onProgress)

    /** 卸载私有引擎（保留「已提醒」标记复位，与引擎页语义一致） */
    fun uninstallEngine(): Boolean = FfplayManager.uninstall()

    /** 该媒体能否走 ffplay 在线预览（false 时 UI 走 JavaFX 落盘兜底或不预览） */
    fun canStreamPreview(media: PreviewMedia): Boolean = FfplayManager.urlFor(media) != null

    private fun kindOf(mime: String?, fileName: String): PreviewMediaKind = when {
        mime?.startsWith("image/") == true -> PreviewMediaKind.IMAGE
        mime?.startsWith("audio/") == true -> PreviewMediaKind.AUDIO
        fileName.endsWith(".jpg", true) || fileName.endsWith(".jpeg", true) ||
            fileName.endsWith(".png", true) || fileName.endsWith(".webp", true) ||
            fileName.endsWith(".gif", true) -> PreviewMediaKind.IMAGE
        fileName.endsWith(".m4a", true) || fileName.endsWith(".mp3", true) ||
            fileName.endsWith(".flac", true) || fileName.endsWith(".wav", true) -> PreviewMediaKind.AUDIO
        else -> PreviewMediaKind.VIDEO
    }
}
