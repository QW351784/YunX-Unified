// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-4：Android 下载页入口（AI-3 的 MainActivity / 导航壳接入本 composable 即可）。
package com.yunx.android.features.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yunx.android.platform.download.AndroidDownloadManagerHolder
import com.yunx.core.download.DownloadDebugLog
import com.yunx.core.download.DownloadSettings
import com.yunx.core.download.DownloadStatus
import com.yunx.core.download.DownloadTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android 下载页：
 * - 输入直链 / m3u8 / 磁力 / ed2k 入队（内置 Range/HLS 引擎；磁力与 ed2k 需 Gopeed 内核可用）；
 * - 任务列表进度 / 暂停继续 / 移除；
 * - 下载设置（线程、并发、限速、保存目录、多源、慢连接抢占、调试日志）。
 */
@Composable
fun YunXDownloadScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val manager = remember { AndroidDownloadManagerHolder.init(context) }
    val tasks by manager.tasks.collectAsState()
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var threads by remember { mutableStateOf(DownloadSettings.from(AndroidDownloadSettingsStoreRef.store(context)).threads.toString()) }
    var maxConcurrent by remember { mutableStateOf(DownloadSettings.from(AndroidDownloadSettingsStoreRef.store(context)).maxConcurrent.toString()) }
    var speedLimit by remember { mutableStateOf(DownloadSettings.from(AndroidDownloadSettingsStoreRef.store(context)).speedLimitKbps.toString()) }
    var downloadDir by remember { mutableStateOf(DownloadSettings.from(AndroidDownloadSettingsStoreRef.store(context)).downloadDir) }
    var multiSource by remember { mutableStateOf(DownloadSettings.from(AndroidDownloadSettingsStoreRef.store(context)).multiSourceEnabled) }
    var slowPreempt by remember { mutableStateOf(DownloadSettings.from(AndroidDownloadSettingsStoreRef.store(context)).slowPreemptEnabled) }
    var debug by remember { mutableStateOf(DownloadSettings.from(AndroidDownloadSettingsStoreRef.store(context)).downloadDebugEnabled) }

    LazyColumn(modifier = modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("下载中心", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { showSettings = !showSettings }) { Text(if (showSettings) "收起设置" else "下载设置") }
            }
            Text(manager.activeSummary(), style = MaterialTheme.typography.bodySmall)
        }
        if (showSettings) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(threads, { threads = it }, label = { Text("线程数（1..512）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(maxConcurrent, { maxConcurrent = it }, label = { Text("并发任务（1..16）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(speedLimit, { speedLimit = it }, label = { Text("限速 KB/s（0=不限）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(downloadDir, { downloadDir = it }, label = { Text("默认保存目录（留空=应用下载目录）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = multiSource, onClick = { multiSource = !multiSource }, label = { Text("多源分片") })
                            FilterChip(selected = slowPreempt, onClick = { slowPreempt = !slowPreempt }, label = { Text("慢连接抢占") })
                            FilterChip(selected = debug, onClick = { debug = !debug }, label = { Text("调试日志") })
                        }
                        Button(onClick = {
                            val store = AndroidDownloadSettingsStoreRef.store(context)
                            DownloadSettings.from(store).copy(
                                threads = threads.toIntOrNull()?.coerceIn(1, 512) ?: 32,
                                maxConcurrent = maxConcurrent.toIntOrNull()?.coerceIn(1, 16) ?: 3,
                                speedLimitKbps = speedLimit.toIntOrNull()?.coerceIn(0, 10_000_000) ?: 0,
                                downloadDir = downloadDir.trim(),
                                multiSourceEnabled = multiSource,
                                slowPreemptEnabled = slowPreempt,
                                downloadDebugEnabled = debug,
                            ).writeTo(store)
                            DownloadDebugLog.setEnabled(debug)
                            showSettings = false
                        }) { Text("保存设置") }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(input, { input = it }, label = { Text("直链 / m3u8 / 磁力 / ed2k") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val text = input.trim()
                            if (text.isEmpty()) return@Button
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        if (text.startsWith("magnet:", true) || text.startsWith("ed2k:", true)) manager.enqueueP2p(text)
                                        else manager.enqueuePastedLink(text)
                                    }
                                }.onSuccess { input = "" }
                            }
                        }) { Text("开始下载") }
                        TextButton(onClick = { manager.clearFinished() }) { Text("清除已完成") }
                    }
                }
            }
        }
        if (tasks.isEmpty()) item { Text("暂无下载任务", style = MaterialTheme.typography.bodySmall) }
        items(tasks.sortedByDescending { it.createdAt }, key = { it.id }) { t -> AndroidTaskCard(t, manager) }
    }
}

private object AndroidDownloadSettingsStoreRef {
    fun store(context: android.content.Context) =
        com.yunx.android.platform.download.AndroidDownloadSettingsStore(context)
}

@Composable
private fun AndroidTaskCard(t: DownloadTask, manager: com.yunx.core.download.DownloadManager) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t.fileName, style = MaterialTheme.typography.titleSmall)
            Text("${DownloadStatus.text(t.status)} · ${t.kind} · ${fmt(t.downloadedSize)}/${if (t.totalSize > 0) fmt(t.totalSize) else "?"} · ${fmt(t.speed)}/s",
                style = MaterialTheme.typography.bodySmall)
            if (t.status == DownloadStatus.RUNNING || t.status == DownloadStatus.PAUSED) {
                val p = t.progress
                if (p >= 0f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (t.errorMsg.isNotBlank()) Text(t.errorMsg.take(160), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when (t.status) {
                    DownloadStatus.RUNNING, DownloadStatus.QUEUED -> TextButton(onClick = { manager.pause(t.id) }) { Text("暂停") }
                    DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELED ->
                        TextButton(onClick = { manager.resume(t.id) }) { Text("继续") }
                }
                TextButton(onClick = { manager.remove(t.id) }) { Text("移除") }
            }
        }
    }
}

private fun fmt(bytes: Long): String {
    if (bytes < 0) return "?"
    if (bytes < 1024) return "${bytes}B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1fKB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1fMB", mb)
    return String.format("%.2fGB", mb / 1024.0)
}
