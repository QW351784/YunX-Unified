// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/cloud
// 桌面文件动作面板：新建/重命名/移动/删除确认/创建分享/取直链（对齐 Android 端语义）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX-Desktop/.../ui/screens/CloudFileSheets.kt、SaveToCloudSheet.kt
package com.yunx.desktop.features.cloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.CloudCapabilities
import com.yunx.core.cloud.CloudFileEntry
import com.yunx.core.cloud.CloudFolderPicker
import com.yunx.core.cloud.CloudNames
import com.yunx.core.cloud.ShareCreateRequest
import com.yunx.core.cloud.ShareInfo
import com.yunx.core.cloud.SharePolicy
import com.yunx.desktop.DesktopStrings
import com.yunx.desktop.DesktopStrings.t
import com.yunx.desktop.platform.fs.DesktopActions

@Composable
fun CreateFolderSheet(vm: DesktopCloudViewModel, onDone: (Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    val error = when {
        name.isEmpty() -> null
        else -> CloudNames.checkCreate(vm.platform, name).reason
    }
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text(t("desktop_cloud_create_folder", "新建文件夹")) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(t("desktop_cloud_folder_name", "文件夹名称")) },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(CloudFolderPicker.pathLabel(vm.state.path, vm.platform), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && error == null,
                onClick = { vm.createFolder(name); onDone(vm.lastError == null) },
            ) { Text(t("desktop_confirm", "确定")) }
        },
        dismissButton = { TextButton({ onDone(false) }) { Text(t("desktop_cancel", "取消")) } },
    )
}

@Composable
fun RenameSheet(vm: DesktopCloudViewModel, file: CloudFileEntry, onDone: (Boolean) -> Unit) {
    var name by remember(file.fid) { mutableStateOf(file.name) }
    val error = if (name == file.name) null else CloudNames.checkRename(vm.platform, name).reason
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text(t("desktop_cloud_rename", "重命名")) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(t("desktop_cloud_rename_new", "新名称")) },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && name != file.name && error == null,
                onClick = { vm.rename(file, name); onDone(vm.lastError == null) },
            ) { Text(t("desktop_confirm", "确定")) }
        },
        dismissButton = { TextButton({ onDone(false) }) { Text(t("desktop_cancel", "取消")) } },
    )
}

@Composable
fun DeleteConfirmSheet(vm: DesktopCloudViewModel, onDone: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text(DesktopStrings.f("desktop_cloud_delete_title", "删除 %1\$s 项", vm.selected().size)) },
        text = { Text(t("desktop_cloud_delete_confirm", "删除后无法恢复，确认继续？")) },
        confirmButton = {
            TextButton({ vm.delete(); onDone(vm.lastError == null) }) { Text(t("desktop_cloud_delete", "删除")) }
        },
        dismissButton = { TextButton({ onDone(false) }) { Text(t("desktop_cancel", "取消")) } },
    )
}

/** 移动目标目录选择：逐级进入，禁止选择当前目录与正在移动的目录本身。 */
@Composable
fun MovePickerSheet(vm: DesktopCloudViewModel, onDone: (Boolean) -> Unit) {
    val root = remember { CloudCapabilities.of(vm.platform).rootFid }
    val stack = remember { mutableStateListOf<Pair<String, String>>(t("desktop_cloud_root", "根目录") to root) }
    var dirs by remember { mutableStateOf<List<CloudFileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val currentId = stack.last().second
    LaunchedEffect(currentId) {
        loading = true
        dirs = vm.listDirectories(currentId)
        loading = false
    }
    val movingIds = remember(vm.state.selection) {
        vm.selected().filter { it.isDir }.map { CloudCapabilities.of(vm.platform).folderId(it) }.toSet()
    }
    val insideMoving = stack.any { it.second in movingIds }
    val canPick = CloudFolderPicker.canPick(currentId, movingIds) && !insideMoving && currentId != vm.state.currentDirId
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text(t("desktop_cloud_move_to", "移动到")) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ if (stack.size > 1) stack.removeAt(stack.lastIndex) }, enabled = stack.size > 1) { Text(t("desktop_cloud_move_prev", "上一级")) }
                    Text(stack.joinToString(" / ") { it.first }, style = MaterialTheme.typography.bodySmall)
                }
                if (loading) Text(t("desktop_cloud_move_loading", "正在读取目录…"))
                else if (dirs.isEmpty()) Text(t("desktop_cloud_move_empty", "此目录下没有子文件夹"), style = MaterialTheme.typography.bodySmall)
                dirs.forEach { dir ->
                    val id = CloudCapabilities.of(vm.platform).folderId(dir)
                    Text(
                        "📁 ${dir.name}",
                        Modifier.fillMaxWidth().clickable { stack.add(dir.name to id) }.padding(vertical = 8.dp),
                    )
                }
                Text(DesktopStrings.f("desktop_cloud_move_target", "目标：%1\$s", stack.last().first), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                if (currentId == vm.state.currentDirId) {
                    Text(t("desktop_cloud_move_same", "目标目录不能是当前目录"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (movingIds.any { it in stack.map { step -> step.second } }) {
                    Text(t("desktop_cloud_move_self", "不能移动到正在移动的文件夹自身"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canPick, onClick = { vm.move(currentId); onDone(vm.lastError == null) }) { Text(t("desktop_cloud_move_here", "移动到此处")) }
        },
        dismissButton = { TextButton({ onDone(false) }) { Text(t("desktop_cancel", "取消")) } },
    )
}

/** 创建分享：有效期档位/提取码输入规则全部来自 SharePolicy，桌面不另写一套。 */
@Composable
fun CreateShareSheet(
    vm: DesktopCloudViewModel,
    onShare: (ShareInfo) -> Unit,
    onDone: () -> Unit,
) {
    val options = remember(vm.platform) { SharePolicy.expireOptions(vm.platform) }
    var expireType by remember(vm.platform) { mutableStateOf(options.firstOrNull()?.value ?: 1) }
    var title by remember { mutableStateOf("") }
    var passcode by remember { mutableStateOf("") }
    var withPassword by remember { mutableStateOf(false) }
    val showPasscode = SharePolicy.showPasscodeInput(vm.platform)
    val request = ShareCreateRequest(
        files = vm.selected(),
        title = title,
        withPassword = withPassword || passcode.isNotBlank(),
        passcode = passcode,
        expireType = expireType,
    )
    val plan = remember(request, vm.platform) { SharePolicy.plan(vm.platform, request) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(DesktopStrings.f("desktop_cloud_share_dialog_title", "创建分享（%1\$s 项）", vm.selected().size)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(t("desktop_cloud_share_title_opt", "分享标题（可选）")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    options.forEach { option ->
                        FilterChip(
                            selected = expireType == option.value,
                            onClick = { expireType = option.value },
                            label = { Text(option.label) },
                        )
                    }
                }
                if (showPasscode) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = withPassword || passcode.isNotBlank(), onCheckedChange = { withPassword = it })
                        Text(t("desktop_cloud_share_passcode_toggle", "设置提取码"), Modifier.weight(1f))
                    }
                    OutlinedTextField(
                        value = passcode,
                        onValueChange = { passcode = it },
                        label = { Text(t("desktop_cloud_share_passcode", "4 位字母或数字提取码")) },
                        singleLine = true,
                        enabled = withPassword || passcode.isNotBlank() || SharePolicy.plan(
                            vm.platform, request.copy(withPassword = true, passcode = "")
                        ).showPasscodeInput,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val hint = SharePolicy.plan(
                        vm.platform, request.copy(withPassword = true, passcode = "")
                    ).hint
                    if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodySmall)
                }
                if (!plan.valid) {
                    Text(plan.reason ?: t("desktop_cloud_share_invalid", "分享参数不合法"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = plan.valid,
                onClick = {
                    vm.createShare(request)
                    vm.lastShare?.let(onShare)
                    onDone()
                },
            ) { Text(t("desktop_cloud_share_create_btn", "创建分享")) }
        },
        dismissButton = { TextButton(onDone) { Text(t("desktop_cancel", "取消")) } },
    )
}

@Composable
fun ShareResultDialog(share: ShareInfo, onDone: () -> Unit) {
    val text = share.url + (share.passcode?.takeIf { it.isNotBlank() }?.let { "  提取码: $it" } ?: "")
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(t("desktop_cloud_share_created", "分享已创建")) },
        text = {
            Column {
                SelectionContainer { Text(text) }
                Text(DesktopStrings.f("desktop_cloud_share_meta", "共 %1\$s 项 · 标题：%2\$s", share.fileCount, share.title.ifBlank { t("desktop_cloud_share_unnamed", "未命名") }), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton({ DesktopActions.copyToClipboard(text); onDone() }) { Text(t("desktop_cloud_share_copy", "复制分享链接")) }
        },
        dismissButton = { TextButton({ DesktopActions.openUrl(share.url); onDone() }) { Text(t("desktop_cloud_share_open", "打开分享页")) } },
    )
}

@Composable
fun DirectLinkDialog(url: String, headers: Map<String, String>, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(t("desktop_cloud_link_title", "下载直链")) },
        text = {
            Column {
                SelectionContainer { Text(url, style = MaterialTheme.typography.bodySmall) }
                Text(DesktopStrings.f("desktop_cloud_link_headers", "已附带鉴权请求头 %1\$s 项（仅保存在内存，不写日志）", headers.size), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton({ DesktopActions.copyToClipboard(url); onDone() }) { Text(t("desktop_cloud_link_copy", "复制链接")) }
        },
        dismissButton = {
            Row {
                TextButton(onDone) { Text(t("desktop_close", "关闭")) }
                TextButton({ DesktopActions.openUrl(url); onDone() }) { Text(t("desktop_cloud_link_open", "用浏览器打开")) }
            }
        },
    )
}
