// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/features/upload
// Android 上传页：多选 → 串行上传 → 进度/取消 → 结果提示；core UploadRunner 统一编排。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../ui/screens/*CloudScreen.kt (上传入口)、data/upload/UploadRunner.kt
// references/yunx_flutter/lib/ui/cloud/upload_progress_dialog.dart
package com.yunx.android.features.upload

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.CloudProviderRegistry
import com.yunx.core.cloud.CloudPlatform
import com.yunx.core.upload.ChunkedUploadIo
import com.yunx.core.upload.JavaNetUploadSender
import com.yunx.core.upload.UploadClock
import com.yunx.core.upload.UploadOutcome
import com.yunx.core.upload.UploadProgress
import com.yunx.core.upload.UploadResult
import com.yunx.core.upload.UploadRunner
import com.yunx.core.upload.UploadSource

@Composable
fun UploadScreen(
    registry: CloudProviderRegistry,
    platform: CloudPlatform,
    accountId: String,
    parentDirId: String = "0",
    onMessage: (String) -> Unit = {},
) {
    val context: Context = LocalContext.current
    var progress by remember { mutableStateOf<UploadProgress?>(null) }
    var outcome by remember { mutableStateOf<UploadOutcome?>(null) }
    val runner = remember {
        UploadRunner(clock = UploadClock { android.os.SystemClock.elapsedRealtime() }, onProgress = { progress = it })
    }
    val pick = rememberUploadPicker(context.contentResolver) { sources, skipped ->
        if (sources.isEmpty()) { onMessage("没有可上传的文件（跳过 $skipped 个）"); return@rememberUploadPicker }
        val spec = runCatching { registry.spec(platform) }.getOrNull()
        if (spec == null) { onMessage("该平台 Provider 未接入"); return@rememberUploadPicker }
        val result = runner.run(sources, { src, cb ->
            ChunkedUploadIo(src, JavaNetUploadSender(), cb)
        }, { io, src ->
            // 协议实现由 CloudProviderSpec 注入；此处通过平台注册表的 upload 走签名/分块/续传。
            runCatching { spec.upload(accountId, parentDirId, src) }
                .getOrDefault(UploadResult.failure("上传协议未接入"))
        })
        outcome = result
    }
    Column(Modifier.padding(16.dp)) {
        Text("上传到 ${platform.label}")
        Button({ pick() }) { Text("选择文件（可多选）") }
        UploadProgressDialog(progress, onCancel = runner::cancel)
        outcome?.let {
            val text = when {
                it.cancelled -> "已取消"
                it.failed > 0 -> "失败 ${it.failed} 个：${it.error.orEmpty()}"
                else -> "成功上传 ${it.uploaded} 个文件"
            }
            Text(text)
        }
    }
}
