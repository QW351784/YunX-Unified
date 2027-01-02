// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/upload
// Windows 端补齐原先缺失的上传：平台切换、多选、进度、取消、分块/续传（core UploadRunner + ChunkedUploadIo）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: 差异清单 §4.3/§10.1（桌面补上传）、references/YunX/.../data/upload/UploadRunner.kt
package com.yunx.desktop.features.upload

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.desktop.DesktopStrings
import com.yunx.desktop.DesktopStrings.t
import com.yunx.core.cloud.CloudCapabilities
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
    parentDirId: String = "",
    onPlatformChange: (CloudPlatform) -> Unit = {},
    onUploaded: (Int) -> Unit = {},
    onMessage: (String) -> Unit = {},
) {
    var progress by remember { mutableStateOf<UploadProgress?>(null) }
    var outcome by remember { mutableStateOf<UploadOutcome?>(null) }
    val runner = remember { UploadRunner(clock = UploadClock { System.currentTimeMillis() }, onProgress = { progress = it }) }
    val targetDir = parentDirId.ifBlank { CloudCapabilities.of(platform).rootFid }
    Column(Modifier.padding(16.dp)) {
        Text(t("desktop_upload_to", "上传到网盘"), style = MaterialTheme.typography.titleMedium)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            registry.wiredPlatforms().forEach { candidate ->
                FilterChip(
                    selected = candidate == platform,
                    onClick = { if (candidate != platform) onPlatformChange(candidate) },
                    label = { Text(candidate.label) },
                )
            }
        }
        Text(DesktopStrings.f("desktop_upload_target", "目标平台：%1\$s · 目标目录：%2\$s", platform.label, targetDir), style = MaterialTheme.typography.bodySmall)
        Button({
            val (sources, skipped) = DesktopUploadPicker.pick(dialog)
            if (sources.isEmpty()) { onMessage(DesktopStrings.f("desktop_upload_empty", "没有可上传的文件（跳过 %1\$s 个）", skipped)); return@Button }
            val spec = runCatching { registry.spec(platform) }.getOrNull()
            if (spec == null) { onMessage(t("desktop_upload_no_provider", "该平台 Provider 未接入")); return@Button }
            val cap = CloudCapabilities.of(platform).action(com.yunx.core.cloud.CloudAction.UPLOAD)
            if (!cap.supported) { onMessage(cap.reason ?: t("desktop_upload_unsupported", "该平台暂不支持上传")); return@Button }
            outcome = runner.run(sources, { src, cb -> ChunkedUploadIo(src, JavaNetUploadSender(), cb) }) { _, src ->
                runCatching { spec.upload(accountId, targetDir, src) }.getOrDefault(UploadResult.failure(t("desktop_upload_protocol", "上传协议未接入")))
            }
            if (outcome?.uploaded ?: 0 > 0) onUploaded(outcome?.uploaded ?: 0)
        }) { Text(t("desktop_upload_choose", "选择文件（可多选）")) }
        UploadProgressDialog(progress, onCancel = runner::cancel)
        outcome?.let {
            Text(when {
                it.cancelled -> t("desktop_upload_cancelled", "已取消")
                it.failed > 0 -> DesktopStrings.f("desktop_upload_failed", "失败 %1\$s 个：%2\$s", it.failed, it.error.orEmpty())
                else -> DesktopStrings.f("desktop_upload_success", "成功上传 %1\$s 个文件", it.uploaded)
            })
        }
    }
}
