/*
 * YunX (云析) - Android stream 1 history screen.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.android.features.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yunx.core.history.HistoryEntry
import com.yunx.core.parse.YunXCoreClient
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(client: YunXCoreClient, onReparse: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var refresh by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(query, refresh) {
        entries = client.historyRepository.search(query.trim())
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("解析历史（最多保留 200 条）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("搜索标题 / 作者 / 链接 / 平台") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { refresh++ }) { Text("刷新") }
            OutlinedButton(onClick = {
                scope.launch { client.historyRepository.clear(); refresh++ }
            }) { Text("清空历史") }
        }
        if (entries.isEmpty()) Text("暂无历史记录。解析成功后会自动记录，直链和请求头不会写入历史。")
        entries.forEach { e ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(e.title.ifBlank { "（无标题）" }, fontWeight = FontWeight.Bold)
                    Text("${e.sourceType} · ${e.platform}" +
                        (if (e.author.isNotBlank()) " · ${e.author}" else "") +
                        (if (e.pwd.isNotBlank()) " · 提取码 ${e.pwd}" else ""),
                        style = MaterialTheme.typography.bodySmall)
                    Text(e.link, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    Text(formatTime(e.lastResolvedAt), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onReparse(e.link) }) { Text("重新解析") }
                        TextButton(onClick = {
                            scope.launch { client.historyRepository.delete(e.id); refresh++ }
                        }) { Text("删除") }
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
