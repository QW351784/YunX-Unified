// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/cloud
// 桌面网盘文件在线预览入口：调用 AI-2 的 PreviewService 端口（不越界修改 windowsApp/platform）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: docs/YunX-Unified分工说明.md §5 (AI-2 提供 JCEF 预览服务 / ffplay)
// references/YunX-Desktop/.../ui/screens/CloudDriveScreen.kt (原版缺网盘列表预览)
package com.yunx.desktop.features.cloud

import com.yunx.core.cloud.PreviewKind
import com.yunx.core.cloud.PreviewRequest

/** AI-2 平台端口的需求签名；AI-3 只调用，不实现、不改 windowsApp 的 platform 目录。 */
interface DesktopPreviewService {
    fun previewImage(url: String, headers: Map<String, String>): Boolean
    fun previewText(url: String, headers: Map<String, String>): Boolean
    fun playMedia(url: String, headers: Map<String, String>, audioOnly: Boolean): Boolean
}

object CloudPreviewLauncher {
    /** headers（Referer/UA/Cookie）只进播放器，不写日志/历史。 */
    fun launch(request: PreviewRequest?, service: DesktopPreviewService?): Boolean {
        if (request == null || service == null) return false
        val headers = request.link.headers
        val url = request.link.url
        return runCatching {
            when (request.kind) {
                PreviewKind.IMAGE -> service.previewImage(url, headers)
                PreviewKind.TEXT -> service.previewText(url, headers)
                PreviewKind.AUDIO -> service.playMedia(url, headers, true)
                PreviewKind.VIDEO -> service.playMedia(url, headers, false)
                PreviewKind.UNSUPPORTED -> false
            }
        }.getOrDefault(false)
    }

    /** 桌面端视频走 ffplay/JCEF，由 AI-2 的实现决定是否可用。 */
    fun unsupportedReason(request: PreviewRequest?): String? = when {
        request == null -> "该文件类型不支持在线预览"
        request.kind == PreviewKind.UNSUPPORTED -> "该文件类型不支持在线预览"
        else -> null
    }
}
