// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/upload
// 桌面上传进度弹窗：与 Android 端同一 UploadProgress 模型。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/ui/cloud/upload_progress_dialog.dart
package com.yunx.desktop.features.upload

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.yunx.desktop.DesktopStrings
import com.yunx.desktop.DesktopStrings.t
import com.yunx.core.upload.UploadProgress

@Composable
fun UploadProgressDialog(progress: UploadProgress?, onCancel: () -> Unit) {
    if (progress == null) return
    AlertDialog(
        onDismissRequest = {},
        title = { Text(DesktopStrings.f("desktop_upload_progress_title", "上传 %1\$s/%2\$s", progress.index, progress.count)) },
        text = {
            Column {
                Text(progress.name)
                Text("${progress.phase.name} · ${progress.sent}/${progress.size} B")
                LinearProgressIndicator(progress = { progress.fraction })
            }
        },
        confirmButton = { TextButton(onCancel) { Text(t("desktop_upload_cancel", "取消上传")) } },
    )
}
