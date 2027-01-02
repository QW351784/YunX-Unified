// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/cloud
// Windows 个人网盘主页：平台切换/目录导航/配额/缩略图/排序/多选/动作栏/预览进入口。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX-Desktop/.../ui/screens/CloudDriveScreen.kt、references/YunX/.../ui/screens/*CloudScreen.kt
package com.yunx.desktop.features.cloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.CloudFileEntry
import com.yunx.core.cloud.CloudPageRoute
import com.yunx.core.cloud.CloudSort
import com.yunx.core.cloud.PreviewKind
import com.yunx.core.cloud.ShareInfo
import com.yunx.desktop.DesktopStrings
import com.yunx.desktop.DesktopStrings.t
import com.yunx.desktop.features.desktop.components.SnackbarController
import com.yunx.desktop.features.desktop.components.SnackbarKind
import com.yunx.desktop.features.desktop.preview.PreviewMedia
import com.yunx.desktop.features.desktop.preview.PreviewService
import com.yunx.desktop.features.desktop.preview.VideoPreviewOverlay
import com.yunx.desktop.platform.fs.DesktopActions

/** 字节数展示：与 core QuotaStatus 同口径。 */
private fun formatBytes(v: Long): String {
    if (v < 1024) return "$v B"
    val units = listOf("KB", "MB", "GB", "TB")
    var x = v.toDouble(); var i = -1
    while (x >= 1024 && i < units.lastIndex) { x /= 1024; i++ }
    return "${((x * 10).toLong() / 10.0)} ${units[i]}"
}

private fun routeLabel(route: CloudPageRoute): String = when (route) {
    CloudPageRoute.CREATE_FOLDER -> t("desktop_cloud_create_folder", "新建文件夹")
    CloudPageRoute.RENAME -> t("desktop_cloud_rename", "重命名")
    CloudPageRoute.MOVE_PICKER -> t("desktop_cloud_move_to", "移动到")
    CloudPageRoute.DELETE_CONFIRM -> t("desktop_cloud_delete", "删除")
    CloudPageRoute.CREATE_SHARE -> t("desktop_cloud_create_share", "创建分享")
    CloudPageRoute.UPLOAD_PICKER -> t("desktop_sub_upload", "上传")
    CloudPageRoute.DIRECT_LINK -> t("desktop_cloud_direct_link", "取直链")
    CloudPageRoute.PREVIEW -> t("desktop_cloud_preview", "预览")
    CloudPageRoute.QUOTA -> t("desktop_cloud_quota_route", "容量")
    CloudPageRoute.SAVE_SHARE -> t("desktop_cloud_save_share", "转存")
    CloudPageRoute.OPEN_FOLDER_AFTER_DOWNLOAD -> t("desktop_cloud_open_folder", "打开保存目录")
}

@Composable
fun CloudDriveScreen(
    vm: DesktopCloudViewModel,
    modifier: Modifier = Modifier,
    onUpload: (com.yunx.core.cloud.CloudPlatform) -> Unit = {},
    onThumbnail: (String?) -> Unit = {},
) {
    val state = vm.state
    var previewMedia by remember { mutableStateOf<PreviewMedia?>(null) }
    var showCreateFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CloudFileEntry?>(null) }
    var showDelete by remember { mutableStateOf(false) }
    var showMove by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var shareResult by remember { mutableStateOf<ShareInfo?>(null) }
    var linkDialog by remember { mutableStateOf<Pair<String, Map<String, String>>?>(null) }

    LaunchedEffect(Unit) { vm.reloadPrefs(); vm.refresh() }
    LaunchedEffect(vm.lastError) {
        vm.lastError?.let { SnackbarController.show(it, SnackbarKind.Error) }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        // 平台切换：按设置「隐藏未登录网盘 / 网盘顺序」过滤
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            vm.visiblePlatforms().forEach { platform ->
                FilterChip(
                    selected = platform == state.platform,
                    onClick = { if (platform != state.platform) vm.open(platform) },
                    label = { Text(platform.label) },
                )
            }
        }
        // 路径面包屑
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton({ if (state.path.isNotEmpty()) vm.navigateTo(-1) }) { Text(t("desktop_cloud_root", "根目录")) }
            state.path.forEachIndexed { index, node ->
                Text("/", style = MaterialTheme.typography.bodySmall)
                TextButton({ vm.navigateTo(index) }) { Text(node.name) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            state.quota?.let {
                Text(DesktopStrings.f("desktop_cloud_quota", "容量：%1\$s", it.display()), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(12.dp))
            }
            Text(DesktopStrings.f("desktop_cloud_summary", "共 %1\$s 项，已选 %2\$s 项", state.files.size, state.selection.size), style = MaterialTheme.typography.bodySmall)
        }
        // 工具栏：排序/刷新/上传
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton({ vm.back() }, enabled = state.path.isNotEmpty()) { Text(t("desktop_cloud_back", "返回上级")) }
            OutlinedButton({ vm.setSort(CloudSort.DIR_FIRST) }) { Text(t("desktop_cloud_sort_dir", "目录优先")) }
            OutlinedButton({ vm.setSort(CloudSort.NAME) }) { Text(t("desktop_cloud_sort_name", "按名称")) }
            OutlinedButton({ vm.setSort(CloudSort.SIZE) }) { Text(t("desktop_cloud_sort_size", "按大小")) }
            OutlinedButton({ vm.setSort(CloudSort.CREATED_AT) }) { Text(t("desktop_cloud_sort_time", "按时间")) }
            Button({ vm.refresh() }) { Text(t("desktop_refresh", "刷新")) }
            Button({ onUpload(state.platform) }, enabled = state.selection.isEmpty() || state.files.isNotEmpty()) { Text(t("desktop_cloud_upload_here", "上传到此网盘")) }
        }
        // 动作栏：由 core CloudPageModel.actions 统一驱动
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            vm.actions().forEach { cell ->
                when (cell.route) {
                    CloudPageRoute.SAVE_SHARE, CloudPageRoute.QUOTA, CloudPageRoute.OPEN_FOLDER_AFTER_DOWNLOAD -> Unit
                    else -> {
                        TextButton(
                            enabled = cell.enabled,
                            onClick = {
                                when (cell.route) {
                                    CloudPageRoute.CREATE_FOLDER -> showCreateFolder = true
                                    CloudPageRoute.RENAME -> renameTarget = vm.selected().singleOrNull()
                                    CloudPageRoute.MOVE_PICKER -> showMove = true
                                    CloudPageRoute.DELETE_CONFIRM -> showDelete = true
                                    CloudPageRoute.CREATE_SHARE -> { vm.clearLastShare(); showShare = true }
                                    CloudPageRoute.UPLOAD_PICKER -> onUpload(state.platform)
                                    CloudPageRoute.DIRECT_LINK -> {
                                        val file = vm.selected().firstOrNull()
                                        if (file == null) SnackbarController.show(t("desktop_cloud_choose_file", "请先选择文件"), SnackbarKind.Warning)
                                        else vm.directLinkFile(file)?.let { link ->
                                            linkDialog = link.url to link.headers
                                        } ?: SnackbarController.show(vm.lastError ?: t("desktop_cloud_direct_link_failed", "获取直链失败"), SnackbarKind.Error)
                                    }
                                    CloudPageRoute.PREVIEW -> {
                                        val target = vm.previewTarget()
                                        if (target == null) {
                                            SnackbarController.show(vm.lastError ?: t("desktop_cloud_choose_preview", "请选择单个可预览的文件"), SnackbarKind.Warning)
                                        } else when (target.kind) {
                                            PreviewKind.AUDIO, PreviewKind.VIDEO -> previewMedia = PreviewService.fromDirectLink(target.link)
                                            PreviewKind.IMAGE, PreviewKind.TEXT -> {
                                                DesktopActions.copyToClipboard(target.link.url)
                                                DesktopActions.openUrl(target.link.url)
                                                SnackbarController.show(t("desktop_cloud_preview_browser", "已复制链接并尝试用浏览器打开预览"), SnackbarKind.Info)
                                            }
                                            PreviewKind.UNSUPPORTED -> SnackbarController.show(t("desktop_cloud_preview_unsupported", "该类型暂不支持预览"), SnackbarKind.Warning)
                                        }
                                    }
                                    else -> Unit
                                }
                            },
                        ) { Text(routeLabel(cell.route)) }
                    }
                }
            }
        }
        vm.lastError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            if (state.files.isEmpty()) {
                item { Text(t("desktop_cloud_empty", "当前目录为空，或尚未登录该网盘账号。"), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
            }
            items(state.visibleFiles(), key = { it.fid }) { file ->
                val checked = file.fid in state.selection
                Row(
                    Modifier.fillMaxWidth().clickable {
                        when {
                            checked -> vm.toggle(file.fid)
                            file.isDir -> vm.enter(file)
                            state.selection.isNotEmpty() -> vm.toggle(file.fid)
                            else -> vm.toggle(file.fid)
                        }
                    }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = checked, onCheckedChange = { vm.toggle(file.fid) })
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (file.isDir) "📁 " else "📄 ") + file.name,
                            maxLines = if (state.prefs.multiLineName) 3 else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!file.isDir) {
                            Text(formatBytes(file.size), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (state.prefs.thumbnails && file.thumbnailUrl != null) {
                        Text(
                            t("desktop_cloud_thumb", "缩略图"),
                            Modifier.clickable { onThumbnail(file.thumbnailUrl) }.padding(horizontal = 8.dp),
                            textDecoration = TextDecoration.Underline,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }

    if (showCreateFolder) CreateFolderSheet(vm) { ok ->
        showCreateFolder = false
        SnackbarController.show(if (ok) t("desktop_cloud_create_ok", "文件夹创建成功") else vm.lastError ?: t("desktop_cloud_create_fail", "创建失败"), if (ok) SnackbarKind.Success else SnackbarKind.Error)
    }
    renameTarget?.let { target ->
        RenameSheet(vm, target) { ok ->
            renameTarget = null
            SnackbarController.show(if (ok) t("desktop_cloud_rename_ok", "重命名成功") else vm.lastError ?: t("desktop_cloud_rename_fail", "重命名失败"), if (ok) SnackbarKind.Success else SnackbarKind.Error)
        }
    }
    if (showDelete) DeleteConfirmSheet(vm) { ok ->
        showDelete = false
        SnackbarController.show(if (ok) t("desktop_cloud_delete_ok", "已删除") else vm.lastError ?: t("desktop_cloud_delete_fail", "删除失败"), if (ok) SnackbarKind.Success else SnackbarKind.Error)
    }
    if (showMove) MovePickerSheet(vm) { ok ->
        showMove = false
        SnackbarController.show(if (ok) t("desktop_cloud_move_ok", "移动成功") else vm.lastError ?: t("desktop_cloud_move_fail", "移动失败"), if (ok) SnackbarKind.Success else SnackbarKind.Error)
    }
    if (showShare) CreateShareSheet(vm, onShare = { shareResult = it }) {
        showShare = false
        if (vm.lastError != null) SnackbarController.show(vm.lastError!!, SnackbarKind.Error)
        else if (vm.lastShare == null) SnackbarController.show(t("desktop_cloud_share_cancel", "取消分享"), SnackbarKind.Info)
    }
    shareResult?.let { ShareResultDialog(it) { shareResult = null } }
    linkDialog?.let { (url, headers) -> DirectLinkDialog(url, headers) { linkDialog = null } }
    VideoPreviewOverlay(previewMedia) { previewMedia = null }
}

@Suppress("unused")
@Composable
private fun EmptyHint(text: String) = Box { Text(text) }
