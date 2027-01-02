// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/upload
// Windows 端补齐原先缺失的上传：多选、进度、取消、分块/续传（core UploadRunner + ChunkedUploadIo）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: 差异清单 §4.3/§10.1（桌面补上传）、references/YunX/.../data/upload/UploadRunner.kt
package com.yunx.desktop.features.upload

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
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.CloudPlatform
import com.yunx.core.cloud.CloudProviderRegistry
import com.yunx.core.upload.ChunkedUploadIo
import com.yunx.core.upload.JavaNetUploadSender
import com.yunx.core.upload.UploadClock
import com.yunx.core.upload.UploadOutcome
import com.yunx.core.upload.UploadProgress
import com.yunx.core.upload.UploadResult
import com.yunx.core.upload.UploadRunner

@Composable
fun UploadScreen(
    registry: CloudProviderRegistry,
    platform: CloudPlatform,
    accountId: String,
    dialog: DesktopFileDialog,
    parentDirId: String = "0",
    onMessage: (String) -> Unit = {},
) {
    var progress by remember { mutableStateOf<UploadProgress?>(null) }
    var outcome by remember { mutableStateOf<UploadOutcome?>(null) }
    val runner = remember { UploadRunner(clock = UploadClock { System.currentTimeMillis() }, onProgress = { progress = it }) }
    Column(Modifier.padding(16.dp)) {
        Text("上传到 ${platform.label}")
        Button({
            val (sources, skipped) = DesktopUploadPicker.pick(dialog)
            if (sources.isEmpty()) { onMessage("没有可上传的文件（跳过 $skipped 个）"); return@Button }
            val spec = runCatching { registry.spec(platform) }.getOrNull()
            if (spec == null) { onMessage("该平台 Provider 未接入"); return@Button }
            outcome = runner.run(sources, { src, cb -> ChunkedUploadIo(src, JavaNetUploadSender(), cb) }) { _, src ->
                runCatching { spec.upload(accountId, parentDirId, src) }.getOrDefault(UploadResult.failure("上传协议未接入"))
            }
        }) { Text("选择文件（可多选）") }
        UploadProgressDialog(progress, onCancel = runner::cancel)
        outcome?.let {
            Text(when {
                it.cancelled -> "已取消"
                it.failed > 0 -> "失败 ${it.failed} 个：${it.error.orEmpty()}"
                else -> "成功上传 ${it.uploaded} 个文件"
            })
        }
    }
}
