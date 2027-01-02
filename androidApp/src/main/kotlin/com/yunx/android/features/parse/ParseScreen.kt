/*
 * YunX (云析) - Android stream 1 parse screen.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.android.features.parse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yunx.core.api.DirectDownloadLink
import com.yunx.core.parse.InputResolution
import com.yunx.core.parse.ResolvedShareDownload
import com.yunx.core.parse.YunXCoreClient
import kotlinx.coroutines.launch

@Composable
fun ParseScreen(client: YunXCoreClient, initialText: String = "") {
    var text by remember(initialText) { mutableStateOf(initialText) }
    var result by remember { mutableStateOf<InputResolution?>(null) }
    var busy by remember { mutableStateOf(false) }
    var download by remember { mutableStateOf<ResolvedShareDownload?>(null) }
    var downloadName by remember { mutableStateOf("") }
    var downloadError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("解析链接 / 口令 / 直链", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            label = { Text("粘贴网盘分享、视频链接、139/迅雷/星海口令或 http(s) 直链") },
        )
        Button(
            enabled = !busy && text.isNotBlank(),
            onClick = {
                scope.launch {
                    busy = true
                    download = null
                    downloadError = null
                    result = client.resolve(text.trim())
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "解析中…" else "识别并解析") }
        if (busy) CircularProgressIndicator()

        when (val r = result) {
            null -> Unit
            is InputResolution.Failure -> Text("解析失败：${r.message}", color = MaterialTheme.colorScheme.error)
            is InputResolution.Unsupported -> Text(r.message, color = MaterialTheme.colorScheme.error)
            is InputResolution.Direct -> {
                Text("已识别为直链", fontWeight = FontWeight.Bold)
                DirectLinkCard(r.link, onCopy = { clipboard.setText(AnnotatedString(it)) })
            }
            is InputResolution.Video -> {
                Text("视频：${r.output.title}", fontWeight = FontWeight.Bold)
                if (r.output.author.isNotBlank()) Text("作者：${r.output.author}")
                if (r.output.notice.isNotBlank()) Text(r.output.notice, color = MaterialTheme.colorScheme.tertiary)
                r.output.toDownloadLinks().forEach { link ->
                    DirectLinkCard(link, onCopy = { clipboard.setText(AnnotatedString(it)) })
                }
                if (r.output.medias.isEmpty()) Text("该作品没有可下载媒体")
            }
            is InputResolution.CloudShare -> {
                Text("网盘：${r.platform.key} · ${r.session.title}", fontWeight = FontWeight.Bold)
                if (r.viaKouling != null) Text("已通过口令解析")
                if (r.entries.isEmpty()) Text("分享根目录为空")
                r.entries.forEach { entry ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(if (entry.isDir) "[目录] ${entry.name}" else entry.name)
                                Text(if (entry.isDir) "" else formatSize(entry.size), style = MaterialTheme.typography.bodySmall)
                            }
                            if (!entry.isDir) {
                                TextButton(onClick = {
                                    scope.launch {
                                        download = null
                                        downloadError = null
                                        downloadName = entry.name
                                        client.resolveDownload(r.platform, r.session, entry).fold(
                                            onSuccess = { download = it },
                                            onFailure = { downloadError = it.message ?: "取直链失败" },
                                        )
                                    }
                                }) { Text("取直链") }
                            }
                        }
                    }
                }
                downloadError?.let { Text("取直链失败：$it", color = MaterialTheme.colorScheme.error) }
                download?.let { d ->
                    Text("已取到直链：$downloadName", fontWeight = FontWeight.Bold)
                    DirectLinkCard(d.download, onCopy = { clipboard.setText(AnnotatedString(it)) })
                    if (d.isHls) Text("HLS/m3u8 流，交给下载层按分片处理")
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun DirectLinkCard(link: DirectDownloadLink, onCopy: (String) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(link.fileName, fontWeight = FontWeight.Bold)
            Text("平台：${link.platform} · 来源：${link.sourceKind}" +
                (if (link.sizeBytes > 0) " · ${formatSize(link.sizeBytes)}" else ""))
            link.mime?.let { Text("类型：$it", style = MaterialTheme.typography.bodySmall) }
            Text(link.url, style = MaterialTheme.typography.bodySmall, maxLines = 4)
            OutlinedButton(onClick = { onCopy(link.url) }) { Text("复制直链") }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes < 0 -> "大小未知"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024 * 1024 * 1024 -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
    else -> String.format("%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
}
