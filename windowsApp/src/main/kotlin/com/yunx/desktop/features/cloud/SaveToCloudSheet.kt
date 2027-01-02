// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/cloud
// 分享转存到个人网盘：目录选择 + 不支持平台的明确原因（蓝奏云「先下载再上传」）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX-Desktop/.../ui/screens/{SaveToCloudSheet,*SaveSheet}.kt
package com.yunx.desktop.features.cloud

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.SharePolicy

@Composable
fun SaveToCloudSheet(
    vm: DesktopCloudViewModel,
    onPickDirectory: (String) -> Unit,
    onDone: () -> Unit,
) {
    val guard = SharePolicy.saveGuard(vm.platform)
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("转存到 ${vm.platform.label}") },
        text = {
            Column(Modifier.padding(8.dp)) {
                if (!guard.supported) Text(guard.reason ?: "该平台暂不支持转存")
                else {
                    Text("当前目录：${vm.state.currentDirId}")
                    Button({ onPickDirectory(vm.state.currentDirId) }) { Text("选择目标目录") }
                }
            }
        },
        confirmButton = { TextButton(onDone) { Text("关闭") } },
    )
}
