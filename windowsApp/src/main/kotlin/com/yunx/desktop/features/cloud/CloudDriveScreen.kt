// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/cloud
// Windows 个人网盘主页：目录/配额/缩略图/排序/多选/动作栏，补桌面原先缺失的缩略图与预览入口。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX-Desktop/.../ui/screens/{CloudDriveScreen,CloudFileSheets}.kt
// references/yunx_flutter/lib/features/drive/cloud_drive_page.dart
package com.yunx.desktop.features.cloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.CloudFolderPicker
import com.yunx.core.cloud.CloudPageRoute
import com.yunx.core.cloud.CloudSort

@Composable
fun CloudDriveScreen(
    vm: DesktopCloudViewModel,
    onRoute: (String) -> Unit = {},
    onThumbnail: (String?) -> Unit = {},
) {
    val state = vm.state
    Column {
        Text(CloudFolderPicker.pathLabel(state.path, state.platform), Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
        state.quota?.let { quota ->
            Text(quota.display(), Modifier.padding(horizontal = 16.dp))
            LinearProgressIndicator(progress = { quota.fraction }, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Button({ vm.back() }) { Text("返回") }
            Button({ vm.setSort(CloudSort.DIR_FIRST) }) { Text("目录优先") }
            Button({ vm.setSort(CloudSort.SIZE) }) { Text("按大小") }
            Button({ vm.refresh() }) { Text("刷新") }
        }
        vm.lastError?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        Row {
            vm.actions().forEach { cell ->
                Button({
                    if (cell.enabled) onRoute(cell.route.name)
                }) { Text(cell.route.name) }
            }
        }
        LazyColumn {
            items(state.visibleFiles()) { file ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        if (state.selection.isNotEmpty()) vm.toggle(file.fid)
                        else if (file.isDir) vm.enter(file)
                        else onRoute(CloudPageRoute.PREVIEW.name)
                    }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = file.fid in state.selection, onCheckedChange = { vm.toggle(file.fid) })
                    Column(Modifier.weight(1f)) {
                        Text(file.name, maxLines = if (state.prefs.multiLineName) 3 else 1)
                        Text("${file.size} B", style = MaterialTheme.typography.bodySmall)
                    }
                    if (state.prefs.thumbnails) file.thumbnailUrl?.let(onThumbnail)
                }
            }
        }
    }
}
