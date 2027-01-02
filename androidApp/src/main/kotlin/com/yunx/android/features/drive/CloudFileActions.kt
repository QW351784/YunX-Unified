// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/features/drive
// 底部动作栏：新建/重命名/移动/删除/创建分享/取直链/预览/上传，动作可用性来自能力矩阵。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/ui/cloud/file_action_sheet.dart、share_file_action_sheet.dart
// references/YunX-Desktop/.../ui/screens/CloudFileSheets.kt
package com.yunx.android.features.drive

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.CloudPageRoute

/** 置灰项显示不支持原因（toast 由宿主接），不做「点了没反应」。 */
@Composable
fun CloudFileActionBar(vm: CloudDriveViewModel, onRoute: (String) -> Unit, onMessage: (String) -> Unit = {}) {
    val actions = vm.actions()
    Row(Modifier.padding(horizontal = 8.dp)) {
        actions.forEach { cell ->
            Button(
                onClick = {
                    if (cell.enabled) onRoute(cell.route.name) else onMessage(cell.reason ?: "该操作当前不可用")
                },
                enabled = true,
            ) { Text(cell.route.name) }
        }
    }
}

/** 创建分享表单参数：有效期档位/提取码输入是否展示全部由 SharePolicy 决定。 */
@Composable
fun CreateShareSheet(vm: CloudDriveViewModel, onCreated: (String) -> Unit, onMessage: (String) -> Unit) {
    val expire = vm.shareExpireOptions()
    Row {
        expire.forEach { option ->
            Button({
                val ok = vm.createShare(
                    com.yunx.core.cloud.ShareCreateRequest(
                        files = vm.state.files.filter { it.fid in vm.state.selection },
                        expireType = option.value,
                    )
                )
                vm.lastShare?.let { onCreated(it.url + (it.passcode?.let { c -> " 提取码:$c" } ?: "")) }
                if (!ok) onMessage(vm.lastError ?: "创建分享失败")
            }) { Text(option.label) }
        }
    }
    if (vm.showPasscodeInput()) Text("提取码输入由宿主表单提供（规则：${vm.platform.name}）")
    vm.saveGuardReason()?.let { Text(it) }
}
