/*
 * YunX (云析) - Windows Desktop stream 1 host screen.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.desktop.features.parse

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yunx.core.account.AccountRecord
import com.yunx.core.account.AccountStore
import com.yunx.core.account.FileAccountStore
import com.yunx.core.api.DirectDownloadLink
import com.yunx.core.history.Bookmark
import com.yunx.core.history.FileBookmarkStore
import com.yunx.core.history.FileHistoryStore
import com.yunx.core.history.HistoryEntry
import com.yunx.core.parse.CloudPlatform
import com.yunx.core.parse.DetectedInput
import com.yunx.core.parse.InputResolution
import com.yunx.core.parse.LinkInputDetector
import com.yunx.core.parse.ResolvedShareDownload
import com.yunx.core.parse.VideoSite
import com.yunx.core.parse.YunXCoreClient
import kotlinx.coroutines.launch
import java.io.File

/** 桌面端流 1 默认存储目录：用户目录下 `.yunx`，真实应用可换到设置里的数据目录。 */
fun createDesktopCoreClient(
    homeDir: File = File(System.getProperty("user.home"), ".yunx"),
    accountStore: AccountStore? = null,
): YunXCoreClient {
    homeDir.mkdirs()
    return YunXCoreClient(
        accountStore = accountStore ?: FileAccountStore(File(homeDir, "accounts.json")),
        historyStore = FileHistoryStore(File(homeDir, "history.json")),
        bookmarkStore = FileBookmarkStore(File(homeDir, "bookmarks.json")),
    )
}

private val DESKTOP_PLATFORMS: List<Pair<String, String>> = buildList {
    CloudPlatform.entries.forEach { add(it.key to it.key) }
    VideoSite.entries.forEach { add("video:${it.name}" to "视频:${it.name}") }
}

private fun credentialKey(platform: String): String = when {
    platform.startsWith("video:") -> "cookie"
    platform in setOf("xunlei", "pan123", "guangya") -> "accessToken"
    platform == "ilanzou" -> "appToken"
    else -> "cookie"
}

@Composable
fun DesktopYunXApp(client: YunXCoreClient) {
    var tab by remember { mutableStateOf(0) }
    var prefill by remember { mutableStateOf("") }
    val tabs = listOf("解析", "账号", "历史", "收藏")
    MaterialTheme {
        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> key(prefill) { DesktopParsePane(client, prefill) }
                1 -> DesktopAccountsPane(client)
                2 -> DesktopHistoryPane(client, onReparse = { prefill = it; tab = 0 })
                else -> DesktopBookmarksPane(client, onReparse = { prefill = it; tab = 0 })
            }
        }
    }
}

@Composable
private fun DesktopParsePane(client: YunXCoreClient, initialText: String) {
    var text by remember(initialText) { mutableStateOf(initialText) }
    var result by remember { mutableStateOf<InputResolution?>(null) }
    var busy by remember { mutableStateOf(false) }
    var download by remember { mutableStateOf<ResolvedShareDownload?>(null) }
    var downloadName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("解析链接 / 口令 / 直链", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 2,
            label = { Text("粘贴网盘分享、视频链接、139/迅雷/星海口令或 http(s) 直链") },
        )
        Button(enabled = !busy && text.isNotBlank(), onClick = {
            scope.launch {
                busy = true; download = null; error = null
                result = client.resolve(text.trim())
                busy = false
            }
        }) { Text(if (busy) "解析中…" else "识别并解析") }

        when (val r = result) {
            null -> Unit
            is InputResolution.Failure -> Text("解析失败：${r.message}", color = MaterialTheme.colorScheme.error)
            is InputResolution.Unsupported -> Text(r.message, color = MaterialTheme.colorScheme.error)
            is InputResolution.Direct -> LinkCard(r.link)
            is InputResolution.Video -> {
                Text("视频：${r.output.title}", fontWeight = FontWeight.Bold)
                if (r.output.author.isNotBlank()) Text("作者：${r.output.author}")
                if (r.output.notice.isNotBlank()) Text(r.output.notice)
                r.output.toDownloadLinks().forEach { LinkCard(it) }
            }
            is InputResolution.CloudShare -> {
                Text("网盘：${r.platform.key} · ${r.session.title}", fontWeight = FontWeight.Bold)
                r.entries.forEach { entry ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(if (entry.isDir) "[目录] ${entry.name}" else entry.name)
                                if (!entry.isDir) Text("大小：${entry.size}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (!entry.isDir) TextButton(onClick = {
                                scope.launch {
                                    download = null; error = null; downloadName = entry.name
                                    client.resolveDownload(r.platform, r.session, entry).fold(
                                        onSuccess = { download = it },
                                        onFailure = { error = it.message ?: "取直链失败" },
                                    )
                                }
                            }) { Text("取直链") }
                        }
                    }
                }
                error?.let { Text("取直链失败：$it", color = MaterialTheme.colorScheme.error) }
                download?.let {
                    Text("已取到直链：$downloadName", fontWeight = FontWeight.Bold)
                    LinkCard(it.download)
                }
            }
        }
    }
}

@Composable
private fun LinkCard(link: DirectDownloadLink) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(link.fileName, fontWeight = FontWeight.Bold)
            Text("平台：${link.platform} · 来源：${link.sourceKind}" +
                (if (link.sizeBytes > 0) " · ${link.sizeBytes} bytes" else ""), style = MaterialTheme.typography.bodySmall)
            SelectionContainer { Text(link.url, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun DesktopAccountsPane(client: YunXCoreClient) {
    var refresh by remember { mutableStateOf(0) }
    var platform by remember { mutableStateOf("quark") }
    var nickname by remember { mutableStateOf("") }
    var credential by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val accounts = remember(refresh) { client.accountStore.all() }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("账号管理（网页登录容器由 AI-2 的 JCEF 接口提供；当前可粘贴 Cookie/Token）", fontWeight = FontWeight.Bold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DESKTOP_PLATFORMS.forEach { (v, label) ->
                FilterChip(selected = platform == v, onClick = { platform = v }, label = { Text(label) })
            }
        }
        OutlinedTextField(value = nickname, onValueChange = { nickname = it }, label = { Text("备注/昵称（可选）") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = credential, onValueChange = { credential = it }, label = { Text("凭证（${credentialKey(platform)}）") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        Button(onClick = {
            val v = credential.trim()
            if (v.isBlank()) message = "凭证不能为空" else {
                val id = if (client.accountStore.get(platform) == null) platform else "$platform:${System.currentTimeMillis() % 100000}"
                client.accountStore.upsert(
                    AccountRecord(
                        id = id, platform = platform, nickname = nickname.trim(),
                        isPrimary = client.accountStore.all(platform).isEmpty(),
                        credentials = mapOf(credentialKey(platform) to v),
                    )
                )
                credential = ""; nickname = ""; message = "已保存"; refresh++
            }
        }) { Text("保存账号") }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        accounts.forEach { acc ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${acc.platform}${if (acc.isPrimary) " · 主账号" else ""}", fontWeight = FontWeight.Bold)
                    if (acc.nickname.isNotBlank()) Text(acc.nickname)
                    Text("凭证字段：${acc.credentials.keys.joinToString().ifBlank { "无" }}", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!acc.isPrimary) TextButton(onClick = { client.accountStore.setPrimary(acc.id); refresh++ }) { Text("设为主账号") }
                        TextButton(onClick = { client.accountStore.remove(acc.id); refresh++ }) { Text("删除") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopHistoryPane(client: YunXCoreClient, onReparse: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var refresh by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query, refresh) { items = client.historyRepository.search(query.trim()) }
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("解析历史（最多 200 条，不保存直链/请求头）", fontWeight = FontWeight.Bold)
        OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("搜索") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { refresh++ }) { Text("刷新") }
            OutlinedButton(onClick = { scope.launch { client.historyRepository.clear(); refresh++ } }) { Text("清空") }
        }
        items.forEach { e ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(e.title.ifBlank { "（无标题）" }, fontWeight = FontWeight.Bold)
                    Text("${e.sourceType} · ${e.platform}" + if (e.author.isNotBlank()) " · ${e.author}" else "", style = MaterialTheme.typography.bodySmall)
                    SelectionContainer { Text(e.link, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onReparse(e.link) }) { Text("重新解析") }
                        TextButton(onClick = { scope.launch { client.historyRepository.delete(e.id); refresh++ } }) { Text("删除") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopBookmarksPane(client: YunXCoreClient, onReparse: (String) -> Unit) {
    var category by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<Bookmark>>(emptyList()) }
    var link by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("") }
    var refresh by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(category, refresh) { items = client.bookmarkRepository.byCategory(category) }
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("链接收藏", fontWeight = FontWeight.Bold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = category == null, onClick = { category = null }, label = { Text("全部") })
            Bookmark.PRESET_CATEGORIES.forEach { c ->
                FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) })
            }
        }
        OutlinedTextField(value = link, onValueChange = { link = it }, label = { Text("分享链接/口令") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("标题（可选）") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = cat, onValueChange = { cat = it }, label = { Text("分类（可选）") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val l = link.trim()
            if (l.isNotBlank()) {
                val platform = when (val d = LinkInputDetector.detect(l)) {
                    is DetectedInput.CloudShare -> d.platform.key
                    is DetectedInput.Video -> d.site.key
                    is DetectedInput.DirectUrl -> runCatching { java.net.URI(d.url).host }.getOrNull().orEmpty()
                    else -> ""
                }
                scope.launch {
                    client.bookmarkRepository.save(Bookmark(link = l, title = title.trim(), platform = platform, category = cat.trim()))
                    link = ""; title = ""; cat = ""; refresh++
                }
            }
        }) { Text("添加收藏") }
        items.forEach { b ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(b.title.ifBlank { "（无标题）" } + if (b.homePinned) " · 首页固定" else "", fontWeight = FontWeight.Bold)
                    Text("${b.category}${if (b.platform.isNotBlank()) " · ${b.platform}" else ""}", style = MaterialTheme.typography.bodySmall)
                    SelectionContainer { Text(b.link, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onReparse(b.link) }) { Text("解析") }
                        TextButton(onClick = { scope.launch { client.bookmarkRepository.toggleHomePin(b.id); refresh++ } }) { Text("切换首页固定") }
                        TextButton(onClick = { scope.launch { client.bookmarkRepository.delete(b.id); refresh++ } }) { Text("删除") }
                    }
                }
            }
        }
    }
}
