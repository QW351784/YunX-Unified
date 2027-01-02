/*
 * YunX (云析) - Android stream 1 bookmarks screen.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.android.features.bookmarks

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import com.yunx.core.history.Bookmark
import com.yunx.core.parse.DetectedInput
import com.yunx.core.parse.LinkInputDetector
import com.yunx.core.parse.YunXCoreClient
import kotlinx.coroutines.launch

@Composable
fun BookmarksScreen(client: YunXCoreClient, onReparse: (String) -> Unit) {
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var categories by remember { mutableStateOf(Bookmark.PRESET_CATEGORIES) }
    var bookmarks by remember { mutableStateOf<List<Bookmark>>(emptyList()) }
    var link by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var newCategory by remember { mutableStateOf("") }
    var refresh by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(selectedCategory, refresh) {
        bookmarks = client.bookmarkRepository.byCategory(selectedCategory)
        categories = client.bookmarkRepository.categories()
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("链接收藏", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = selectedCategory == null, onClick = { selectedCategory = null }, label = { Text("全部") })
            categories.forEach { c ->
                FilterChip(selected = selectedCategory == c, onClick = { selectedCategory = c }, label = { Text(c) })
            }
        }
        OutlinedTextField(value = link, onValueChange = { link = it }, label = { Text("分享链接/口令") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("标题（可选）") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(value = newCategory, onValueChange = { newCategory = it }, label = { Text("分类（留空为未分类，可填视频/文档/软件等）") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = {
            val l = link.trim()
            if (l.isBlank()) {
                message = "链接不能为空"
            } else {
                scope.launch {
                    val platform = when (val d = LinkInputDetector.detect(l)) {
                        is DetectedInput.CloudShare -> d.platform.key
                        is DetectedInput.Video -> d.site.key
                        is DetectedInput.DirectUrl -> runCatching { java.net.URI(d.url).host }.getOrNull().orEmpty()
                        else -> ""
                    }
                    client.bookmarkRepository.save(
                        Bookmark(link = l, title = title.trim(), platform = platform, category = newCategory.trim())
                    )
                    link = ""; title = ""; newCategory = ""; message = "已收藏"
                    refresh++
                }
            }
        }) { Text("添加收藏") }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        if (bookmarks.isEmpty()) Text("该分类下暂无收藏。")
        bookmarks.forEach { b ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(b.title.ifBlank { "（无标题）" } + if (b.homePinned) " · 首页固定(${b.homeLabel})" else "",
                        fontWeight = FontWeight.Bold)
                    Text("${b.category}${if (b.platform.isNotBlank()) " · ${b.platform}" else ""}", style = MaterialTheme.typography.bodySmall)
                    Text(b.link, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onReparse(b.link) }) { Text("解析") }
                        TextButton(onClick = {
                            scope.launch { client.bookmarkRepository.toggleHomePin(b.id); refresh++ }
                        }) { Text(if (b.homePinned) "取消固定" else "固定首页") }
                        TextButton(onClick = {
                            scope.launch { client.bookmarkRepository.delete(b.id); refresh++ }
                        }) { Text("删除") }
                    }
                }
            }
        }
    }
}
