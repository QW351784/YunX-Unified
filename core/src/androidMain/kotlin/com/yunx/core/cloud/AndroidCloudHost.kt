// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// Android 平台适配：动态取色种子、真实 MIME 打开、预览分类与资源适配。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../ui/theme/ThemeController.kt、ui/preview/CloudPreview.kt
// references/yunx_flutter/lib/data/settings/app_settings.dart (systemSeedColor)
// AI-5 CONTRACT_CHANGES.md 登记的 com.yunx.core.i18n.SystemSeedColorProvider
package com.yunx.core.cloud

import android.os.Build

/** Android 12+ 动态取色可用性；与 Flutter _systemSeedColor「0=不可用」同口径。 */
object AndroidCloudHost : com.yunx.core.i18n.SystemSeedColorProvider {
    fun dynamicColorSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /** 由宿主注入 dynamicColorScheme 的 primary；不可用时返回 0。 */
    var seedColorProvider: () -> Long = { 0L }
    override fun systemSeedColor(): Long = if (dynamicColorSupported()) seedColorProvider() else 0L

    /** 真实 MIME 打开：文件名后缀与平台 mime 冲突时以 mime 为准，都不认得就兜底通配。 */
    fun mimeForOpen(file: CloudFileEntry): String {
        val explicit = file.mime?.substringBefore(';')?.trim()
        if (!explicit.isNullOrBlank() && explicit.contains('/') && explicit != "application/octet-stream") return explicit
        return when (CloudPageModel.ext(file.name)) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "mp4", "mkv", "webm" -> "video/*"
            "mp3", "flac", "m4a", "aac" -> "audio/*"
            "txt", "md", "log", "json" -> "text/plain"
            "apk" -> "application/vnd.android.package-archive"
            else -> "*/*"
        }
    }

    /** 预览能力：图片用 Coil、音视频用 Media3、文本走 PreviewTextLoader。 */
    fun previewComponent(kind: PreviewKind): String = when (kind) {
        PreviewKind.IMAGE -> "Coil3"
        PreviewKind.TEXT -> "PreviewTextLoader"
        PreviewKind.AUDIO, PreviewKind.VIDEO -> "Media3"
        PreviewKind.UNSUPPORTED -> ""
    }
}
