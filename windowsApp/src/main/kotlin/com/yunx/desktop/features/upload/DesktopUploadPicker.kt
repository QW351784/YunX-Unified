// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/upload
// 桌面上传多选：调 AI-2 的原生文件对话框端口，core/JvmUploadSource 读区间字节。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: docs/YunX-Unified分工说明.md §4.1 (windowsApp/platform 原生对话框归 AI-2)
// references/yunx_flutter/lib/data/upload/upload_picker.dart
package com.yunx.desktop.features.upload

import com.yunx.core.upload.JvmUploadSource
import com.yunx.core.upload.UploadSource

/** AI-2 的 IFileDialog 需求签名；AI-3 只调用。 */
interface DesktopFileDialog {
    fun pickFiles(allowMultiple: Boolean): List<String>
}

object DesktopUploadPicker {
    fun pick(dialog: DesktopFileDialog): Pair<List<UploadSource>, Int> {
        val paths = runCatching { dialog.pickFiles(true) }.getOrDefault(emptyList())
        val sources = paths.mapNotNull(JvmUploadSource::resolve)
        return sources to (paths.size - sources.size)
    }
}
