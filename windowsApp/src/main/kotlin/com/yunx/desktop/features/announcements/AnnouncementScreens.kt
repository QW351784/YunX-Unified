// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows 桌面端 公告列表/详情/启动弹窗
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../ui/screens/{AnnouncementListScreen,AnnouncementDetailScreen,AnnouncementScreen}.kt
// references/yunx_flutter/lib/features/announcements/ *
package com.yunx.desktop.features.announcements

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.announcement.AnnouncementResult
import com.yunx.core.settings.YunXServices

@Composable
fun AnnouncementListScreen(services: YunXServices) {
    var detailId by remember { mutableStateOf<String?>(null) }
    val list = services.announcements.list()
    Column {
        Text(services.strings["announcement_unread"], Modifier.padding(16.dp))
        LazyColumn {
            items(list) { item ->
                Column(Modifier.fillMaxWidth().clickable { detailId = item.id }.padding(16.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                    Text(item.summary, style = MaterialTheme.typography.bodySmall)
                }
            }
            item { Button({ services.announcements.loadMore() }) { Text(services.strings["announcement_load_more"]) } }
        }
        detailId?.let { id ->
            val result = services.announcements.detail(id)
            AlertDialog(
                onDismissRequest = { detailId = null },
                title = { Text((result as? AnnouncementResult.Success)?.data?.title ?: services.strings["announcement_detail_title"]) },
                text = { Text((result as? AnnouncementResult.Success)?.data?.content.orEmpty()) },
                confirmButton = { TextButton({ detailId = null }) { Text(services.strings["announcement_read"]) } },
            )
        }
    }
}

/** 启动弹窗：只弹置顶且未读的一条（口径由 AnnouncementReadStore 决定）。 */
@Composable
fun AnnouncementPopup(services: YunXServices) {
    val candidate = remember { services.announcements.checkOnStartup() } ?: return
    AlertDialog(
        onDismissRequest = { services.announcements.markRead(candidate.id) },
        title = { Text(candidate.title) },
        text = { Text(candidate.summary) },
        confirmButton = { TextButton({ services.announcements.markRead(candidate.id) }) { Text(services.strings["announcement_read"]) } },
    )
}
