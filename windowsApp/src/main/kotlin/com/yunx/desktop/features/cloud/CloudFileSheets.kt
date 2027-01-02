// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/cloud
// 桌面文件动作面板：新建/重命名/删除确认/创建分享/取直链（文档对齐 Android 端语义）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX-Desktop/.../ui/screens/CloudFileSheets.kt、SaveToCloudSheet.kt
package com.yunx.desktop.features.cloud

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.SharePolicy

@Composable
fun CreateFolderSheet(vm: DesktopCloudViewModel, onDone: () -> Unit) {
    var name by remember { mutableStateOf("新建文件夹") }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("新建文件夹") },
        text = { Column { Text("名称：$name"); Text("输入控件由宿主表单注入（core CloudNames.validate 校验）") } },
        confirmButton = { TextButton({ vm.createFolder(name); onDone() }) { Text("确定") } },
        dismissButton = { TextButton(onDone) { Text("取消") } },
    )
}

@Composable
fun DeleteConfirmSheet(vm: DesktopCloudViewModel, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("删除 ${vm.selected().size} 项") },
        text = { Text("删除后无法恢复，确认继续？") },
        confirmButton = { TextButton({ vm.delete(); onDone() }) { Text("删除") } },
        dismissButton = { TextButton(onDone) { Text("取消") } },
    )
}

/** 创建分享：有效期档位/提取码输入规则全部来自 SharePolicy，桌面不另写一套。 */
@Composable
fun CreateShareSheet(vm: DesktopCloudViewModel, onMessage: (String) -> Unit, onDone: () -> Unit) {
    Row(Modifier.padding(8.dp)) {
        SharePolicy.expireOptions(vm.platform).forEach { option ->
            Button({
                val ok = vm.createShare(
                    com.yunx.core.cloud.ShareCreateRequest(
                        files = vm.selected(), expireType = option.value,
                    )
                )
                vm.lastShare?.let { onMessage(it.url + (it.passcode?.let { c -> " 提取码:$c" } ?: "")) }
                if (!ok) onMessage(vm.lastError ?: "创建分享失败")
                onDone()
            }) { Text(option.label) }
        }
    }
    if (SharePolicy.showPasscodeInput(vm.platform)) Text("提取码输入由宿主表单提供")
}
