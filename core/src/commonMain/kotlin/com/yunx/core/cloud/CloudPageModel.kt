// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 两端共用的云盘页面动作/路由与预览分类：Android 与 Windows 语义一致，平台差异只落在宿主实现。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/ui/cloud/file_action_sheet.dart、share_file_action_sheet.dart
// references/YunX/.../ui/preview/{CloudPreview,PreviewLauncher}.kt
// references/YunX-Desktop/.../ui/screens/CloudFileSheets.kt、SaveToCloudSheet.kt
package com.yunx.core.cloud

/** 预览分类：Android 用 Media3/Coil，Windows 调 AI-2 PreviewService。 */
enum class PreviewKind { IMAGE, TEXT, AUDIO, VIDEO, UNSUPPORTED }

data class PreviewRequest(val file: CloudFileEntry, val link: com.yunx.core.api.DirectDownloadLink, val kind: PreviewKind)

/** 页面动作路由：两端用同一组名字，宿主各接各的页面/服务。 */
enum class CloudPageRoute {
    CREATE_FOLDER, RENAME, MOVE_PICKER, DELETE_CONFIRM, CREATE_SHARE, SAVE_SHARE,
    UPLOAD_PICKER, DIRECT_LINK, PREVIEW, QUOTA, OPEN_FOLDER_AFTER_DOWNLOAD,
}

/** 动作可用性 + 不支持原因，UI 用它决定显示、置灰还是弹原因。 */
data class CloudActionAvailability(val route: CloudPageRoute, val enabled: Boolean, val reason: String? = null)

object CloudPageModel {
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "avif")
    private val TEXT_EXT = setOf("txt", "md", "json", "xml", "log", "ini", "csv", "srt", "ass", "lrc", "yaml", "yml")
    private val AUDIO_EXT = setOf("mp3", "m4a", "flac", "wav", "aac", "ogg", "ape", "wma")
    private val VIDEO_EXT = setOf("mp4", "mkv", "mov", "avi", "flv", "webm", "m3u8", "ts", "wmv", "mpg")

    fun ext(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun previewKind(file: CloudFileEntry): PreviewKind {
        if (file.isDir) return PreviewKind.UNSUPPORTED
        val e = ext(file.name)
        return when {
            e in IMAGE_EXT || file.mime?.startsWith("image/") == true -> PreviewKind.IMAGE
            e in TEXT_EXT || file.mime?.startsWith("text/") == true -> PreviewKind.TEXT
            e in AUDIO_EXT || file.mime?.startsWith("audio/") == true -> PreviewKind.AUDIO
            e in VIDEO_EXT || file.mime?.startsWith("video/") == true -> PreviewKind.VIDEO
            else -> PreviewKind.UNSUPPORTED
        }
    }

    fun canPreview(file: CloudFileEntry): Boolean = previewKind(file) != PreviewKind.UNSUPPORTED

    /** 预览请求头带进播放器（Referer/UA/Cookie），但不写日志：只输出 safeLogText 口径。 */
    fun previewRequest(file: CloudFileEntry, link: com.yunx.core.api.DirectDownloadLink): PreviewRequest? =
        if (!canPreview(file)) null else PreviewRequest(file, link, previewKind(file))

    /** 页面动作矩阵：能力矩阵 + 设置联动（缩略图/完成后打开文件夹/隐藏未登录）。 */
    fun actions(
        state: CloudBrowserState,
        loggedIn: Boolean = true,
        downloadFinished: Boolean = false,
    ): List<CloudActionAvailability> {
        val set = CloudCapabilities.of(state.platform)
        fun cell(route: CloudPageRoute, action: CloudAction, extra: Boolean = true) =
            CloudActionAvailability(route, set.action(action).supported && loggedIn && extra, set.action(action).reason)
        return listOf(
            cell(CloudPageRoute.CREATE_FOLDER, CloudAction.CREATE_FOLDER),
            cell(CloudPageRoute.RENAME, CloudAction.RENAME, state.selection.size == 1),
            cell(CloudPageRoute.MOVE_PICKER, CloudAction.MOVE, state.selection.isNotEmpty()),
            cell(CloudPageRoute.DELETE_CONFIRM, CloudAction.DELETE, state.selection.isNotEmpty()),
            cell(CloudPageRoute.CREATE_SHARE, CloudAction.SHARE_CREATE, state.selection.isNotEmpty()),
            cell(CloudPageRoute.SAVE_SHARE, CloudAction.SHARE_SAVE),
            cell(CloudPageRoute.UPLOAD_PICKER, CloudAction.UPLOAD),
            cell(CloudPageRoute.DIRECT_LINK, CloudAction.DIRECT_LINK, state.selection.isNotEmpty()),
            cell(CloudPageRoute.PREVIEW, CloudAction.PREVIEW, state.selection.size == 1 && state.files.any { it.fid in state.selection && canPreview(it) }),
            cell(CloudPageRoute.QUOTA, CloudAction.PATH_QUOTA, state.quota != null),
            CloudActionAvailability(
                CloudPageRoute.OPEN_FOLDER_AFTER_DOWNLOAD,
                state.prefs.openFolderAfterDownload && downloadFinished,
            ),
        )
    }
}
