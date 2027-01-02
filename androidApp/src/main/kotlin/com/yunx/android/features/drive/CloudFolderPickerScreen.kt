// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/features/drive
// 移动/转存共用的目录选择器：只列目录、可逐级进入、禁止选到自身或子级。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/ui/cloud/cloud_folder_picker.dart
package com.yunx.android.features.drive

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.CloudBrowserState
import com.yunx.core.cloud.CloudFolderPicker
import com.yunx.core.cloud.CloudProviderRegistry

@Composable
fun CloudFolderPickerScreen(
    initial: CloudBrowserState,
    registry: CloudProviderRegistry,
    accountId: String,
    movingDirIds: Set<String> = emptySet(),
    onPick: (String) -> Unit,
) {
    var state by remember { mutableStateOf(initial) }
    val dirs = CloudFolderPicker.directories(state.files)
    Column {
        Text(CloudFolderPicker.pathLabel(state.path, state.platform), Modifier.padding(16.dp))
        LazyColumn {
            items(dirs) { dir ->
                val id = com.yunx.core.cloud.CloudCapabilities.of(state.platform).folderId(dir)
                Text(
                    dir.name,
                    Modifier.fillMaxWidth().clickable(enabled = CloudFolderPicker.canPick(id, movingDirIds)) {
                        state = state.enter(dir)
                        state = state.copy(files = runCatching { registry.spec(state.platform).listFiles(accountId, id) }.getOrDefault(emptyList()))
                    }.padding(12.dp),
                )
            }
        }
        Button({
            if (CloudFolderPicker.canPick(state.currentDirId, movingDirIds)) onPick(state.currentDirId)
        }) { Text("选择当前目录") }
        Button({ state = state.back() }) { Text("上一级") }
    }
}
