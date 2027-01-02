// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/features/upload
// 上传进度弹窗：第几个/共几个、阶段、已传/总量、取消；与 Flutter upload_progress_dialog 同口径。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/ui/cloud/upload_progress_dialog.dart
// references/YunX/.../data/upload/UploadRunner.kt (UploadProgress)
package com.yunx.android.features.upload

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.yunx.core.upload.UploadProgress

@Composable
fun UploadProgressDialog(progress: UploadProgress?, onCancel: () -> Unit) {
    if (progress == null) return
    AlertDialog(
        onDismissRequest = {},
        title = { Text("上传 ${progress.index}/${progress.count}") },
        text = {
            Column {
                Text(progress.name)
                Text("${progress.phase.name} · ${progress.sent}/${progress.size} B")
                LinearProgressIndicator(progress = { progress.fraction })
                if (progress.cancelling) Text("正在取消…")
            }
        },
        confirmButton = { TextButton(onCancel) { Text("取消上传") } },
    )
}
