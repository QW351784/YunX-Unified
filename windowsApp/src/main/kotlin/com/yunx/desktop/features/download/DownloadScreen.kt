// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-4：Windows 桌面下载页（任务队列 / Gopeed 引擎 / 下载设置 / Tracker / 调试）。
package com.yunx.desktop.features.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.download.DownloadDebugLog
import com.yunx.core.download.DownloadSettingKeys
import com.yunx.core.download.DownloadSettings
import com.yunx.core.download.DownloadStatus
import com.yunx.core.download.DownloadTask
import com.yunx.core.gopeed.GopeedKernelProvisioner
import com.yunx.core.p2p.TrackerList
import com.yunx.desktop.features.desktop.components.PermanentVerticalScrollbar
import com.yunx.desktop.features.desktop.components.SnackbarController
import com.yunx.desktop.features.desktop.components.SnackbarKind
import com.yunx.desktop.platform.PlatformContext
import com.yunx.desktop.platform.fs.DesktopActions
import com.yunx.desktop.platform.prefs.SettingsBridge
import com.yunx.desktop.platform.proc.GopeedProcessHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File

private enum class DownloadTab(val label: String) {
    TASKS("下载任务"), ENGINE("Gopeed 引擎"), SETTINGS("下载设置"), TRACKERS("Tracker / P2P"), DEBUG("下载调试")
}

@Composable
fun DownloadScreen(onBack: () -> Unit) {
    val manager = DesktopDownloadService.manager
    val tasks by manager.tasks.collectAsState()
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(DownloadTab.TASKS) }
    var input by remember { mutableStateOf("") }
    val scroll = rememberScrollState()

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 24.dp, top = 20.dp, end = 32.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("下载中心", style = MaterialTheme.typography.headlineMedium)
                        Text("引擎：${DesktopDownloadService.settings().engine} · ${manager.activeSummary()}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onBack) { Text("返回首页") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DownloadTab.entries.forEach { t ->
                        FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(t.label) })
                    }
                }
                when (tab) {
                    DownloadTab.TASKS -> TasksTab(tasks, input, { input = it }, scope, manager)
                    DownloadTab.ENGINE -> EngineTab(scope)
                    DownloadTab.SETTINGS -> SettingsTab(scope)
                    DownloadTab.TRACKERS -> TrackersTab(scope)
                    DownloadTab.DEBUG -> DebugTab(tasks, scope)
                }
            }
            PermanentVerticalScrollbar(state = scroll, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
private fun TasksTab(
    tasks: List<DownloadTask>,
    input: String,
    onInput: (String) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    manager: com.yunx.core.download.DownloadManager,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("粘贴直链 / m3u8 / 磁力 / ed2k / .torrent 路径", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = input, onValueChange = onInput, modifier = Modifier.weight(1f),
                    singleLine = true, placeholder = { Text("https://… 或 magnet:?xt=…") })
                Button(onClick = {
                    val text = input.trim()
                    if (text.isEmpty()) return@Button
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                when {
                                    text.startsWith("magnet:", true) || text.startsWith("ed2k:", true) || text.endsWith(".torrent", true) ->
                                        manager.enqueueP2p(text)
                                    text.contains(".m3u8", true) -> manager.enqueuePastedLink(text)
                                    else -> manager.enqueuePastedLink(text)
                                }
                            }
                        }.onSuccess { onInput("") }.onFailure {
                            SnackbarController.show("入队失败：${it.message}", SnackbarKind.Error)
                        }
                    }
                }) { Text("开始下载") }
            }
        }
    }
    if (tasks.isEmpty()) {
        Text("暂无下载任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    tasks.sortedByDescending { it.createdAt }.forEach { t -> TaskCard(t, scope, manager) }
}

@Composable
private fun TaskCard(t: DownloadTask, scope: kotlinx.coroutines.CoroutineScope, manager: com.yunx.core.download.DownloadManager) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.fileName, style = MaterialTheme.typography.titleSmall)
                    Text("${DownloadStatus.text(t.status)} · ${t.kind} · ${t.engine} · ${fmt(t.downloadedSize)}/${if (t.totalSize > 0) fmt(t.totalSize) else "?"} · ${fmt(t.speed)}/s",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (t.status) {
                        DownloadStatus.RUNNING, DownloadStatus.QUEUED -> TextButton(onClick = { manager.pause(t.id) }) { Text("暂停") }
                        DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELED ->
                            TextButton(onClick = { manager.resume(t.id) }) { Text("继续") }
                    }
                    if (t.status == DownloadStatus.COMPLETED) {
                        TextButton(onClick = {
                            val path = t.savePath.ifBlank { File(t.saveDir, t.fileName).absolutePath }
                            if (File(path).isDirectory) DesktopActions.openDirectory(path)
                            else DesktopActions.revealFile(path)
                        }) { Text("打开") }
                    }
                    TextButton(onClick = { manager.remove(t.id) }) { Text("移除") }
                }
            }
            if (t.status == DownloadStatus.RUNNING || t.status == DownloadStatus.PAUSED) {
                val p = t.progress
                if (p >= 0f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (t.errorMsg.isNotBlank()) {
                Text(t.errorMsg.take(200), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun EngineTab(scope: kotlinx.coroutines.CoroutineScope) {
    val engine = DesktopDownloadService.gopeedEngine
    var state by remember { mutableStateOf(GopeedProcessHost.state.value) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val client = remember { OkHttpClient() }
    val settings = DesktopDownloadService.settings()
    val downloadDir = File(settings.downloadDir.ifBlank {
        File(PlatformContext.dataDir, "downloads").absolutePath
    }).also { it.mkdirs() }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Gopeed 内核（BT / 磁力 / ed2k 分流引擎，不做种）", style = MaterialTheme.typography.titleMedium)
            Text("当前状态：$state · 内核：${if (GopeedProcessHost.isInstalled()) GopeedProcessHost.exeFile().absolutePath else "未安装"}",
                style = MaterialTheme.typography.bodySmall)
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        message = "正在解析官方最新 Release…"
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val req = Request.Builder().url(GopeedKernelProvisioner.RELEASES_LATEST_URL)
                                    .header("User-Agent", "YunX-Unified").get().build()
                                client.newCall(req).execute().use { resp ->
                                    if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                                    val json = JSONObject(resp.body?.string().orEmpty())
                                    val plan = engine.resolvePlan(json, SettingsBridge.githubMirrorPrefix)
                                    engine.installFromDownload(plan, client) { p ->
                                        message = "${p.stage} ${p.message} ${p.downloaded}/${p.total}"
                                    }
                                }
                            }
                        }.onSuccess { DesktopGopeedHost.syncInstalledState(); state = GopeedProcessHost.state.value; message = "内核已安装：${it.absolutePath}" }
                            .onFailure { message = "安装失败：${it.message}" }
                        busy = false
                    }
                }) { Text(if (busy) "处理中…" else "下载 / 更新官方内核") }

                OutlinedButton(enabled = !busy && state != GopeedProcessHost.State.RUNNING, onClick = {
                    busy = true
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) { engine.ensureStarted(downloadDir, DesktopDownloadService.settings()) }
                        }.onSuccess { state = GopeedProcessHost.state.value; message = "引擎已启动，端口 $it" }
                            .onFailure { message = "启动失败：${it.message}" }
                        busy = false
                    }
                }) { Text("启动引擎") }

                OutlinedButton(enabled = !busy && state == GopeedProcessHost.State.RUNNING, onClick = {
                    runCatching { engine.stop() }
                    state = GopeedProcessHost.state.value
                    message = "引擎已停止"
                }) { Text("停止引擎") }

                OutlinedButton(enabled = !busy, onClick = {
                    val picked = DesktopActions.pickFile(listOf("Gopeed 内核" to "*.zip;*.exe")) ?: return@OutlinedButton
                    busy = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { engine.importLocal(File(picked)) } }
                            .onSuccess { DesktopGopeedHost.syncInstalledState(); state = GopeedProcessHost.state.value; message = "已导入：${it.absolutePath}" }
                            .onFailure { message = "导入失败：${it.message}" }
                        busy = false
                    }
                }) { Text("本地导入 zip/exe") }

                OutlinedButton(enabled = !busy && GopeedProcessHost.isInstalled(), onClick = {
                    runCatching { engine.uninstall() }
                    DesktopGopeedHost.syncInstalledState()
                    state = GopeedProcessHost.state.value
                    message = "内核算已卸载（保留数据目录）"
                }) { Text("卸载内核") }
            }
            Text("引擎日志：${DesktopGopeedHost.logFile().absolutePath}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsTab(scope: kotlinx.coroutines.CoroutineScope) {
    val current = remember { DesktopDownloadService.settings() }
    var engine by remember { mutableStateOf(current.engine) }
    var threads by remember { mutableStateOf(current.threads.toString()) }
    var maxConcurrent by remember { mutableStateOf(current.maxConcurrent.toString()) }
    var speedLimit by remember { mutableStateOf(current.speedLimitKbps.toString()) }
    var downloadDir by remember { mutableStateOf(current.downloadDir) }
    var readBufferKb by remember { mutableStateOf(current.readBufferKb.toString()) }
    var proxyMode by remember { mutableStateOf(current.proxyMode) }
    var proxyHost by remember { mutableStateOf(current.proxyHost) }
    var proxyPort by remember { mutableStateOf(if (current.proxyPort > 0) current.proxyPort.toString() else "") }
    var multiSource by remember { mutableStateOf(current.multiSourceEnabled) }
    var slowPreempt by remember { mutableStateOf(current.slowPreemptEnabled) }
    var fullSha by remember { mutableStateOf(current.fullSha256Enabled) }
    var debugEnabled by remember { mutableStateOf(current.downloadDebugEnabled) }
    var openFolder by remember { mutableStateOf(current.openFolderAfterDownload) }
    var dht by remember { mutableStateOf(current.dhtEnabled) }
    var gopeedAuto by remember { mutableStateOf(current.gopeedAutoStart) }
    var gopeedConn by remember { mutableStateOf(current.gopeedConnections.toString()) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("下载设置（写入契约键，与 AI-5 设置中心共用）", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("builtin" to "内置引擎", "gopeed" to "Gopeed 引擎", "baiduP2p" to "百度 P2P").forEach { (v, l) ->
                    FilterChip(selected = engine == v, onClick = { engine = v }, label = { Text(l) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingField("线程（1..512）", threads, { threads = it }, Modifier.weight(1f))
                SettingField("并发任务（1..16）", maxConcurrent, { maxConcurrent = it }, Modifier.weight(1f))
                SettingField("限速 KB/s（0=不限）", speedLimit, { speedLimit = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingField("默认保存目录", downloadDir, { downloadDir = it }, Modifier.weight(2f))
                OutlinedButton(onClick = { DesktopActions.pickDirectory()?.let { downloadDir = it } }) { Text("选择目录") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingField("读缓冲 KB（16..4096）", readBufferKb, { readBufferKb = it }, Modifier.weight(1f))
                SettingField("代理 host", proxyHost, { proxyHost = it }, Modifier.weight(1f))
                SettingField("端口", proxyPort, { proxyPort = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("direct" to "直连", "system" to "系统代理", "manual" to "手动代理").forEach { (v, l) ->
                    FilterChip(selected = proxyMode == v, onClick = { proxyMode = v }, label = { Text(l) })
                }
            }
            ToggleRow("多源分片（C2）", multiSource) { multiSource = it }
            ToggleRow("慢连接抢占（卡住自动换连接）", slowPreempt) { slowPreempt = it }
            ToggleRow("完成后校验整文件 SHA-256", fullSha) { fullSha = it }
            ToggleRow("下载调试日志（仅内存，关闭即清空）", debugEnabled) { debugEnabled = it }
            ToggleRow("完成后打开保存目录", openFolder) { openFolder = it }
            ToggleRow("Gopeed 启动时自动拉起引擎", gopeedAuto) { gopeedAuto = it }
            ToggleRow("DHT 开启", dht) { dht = it }
            SettingField("Gopeed 连接数（1..512）", gopeedConn, { gopeedConn = it }, Modifier.width(260.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val next = current.copy(
                        engine = engine, threads = threads.toIntOrNull()?.coerceIn(1, 512) ?: 32,
                        maxConcurrent = maxConcurrent.toIntOrNull()?.coerceIn(1, 16) ?: 3,
                        speedLimitKbps = speedLimit.toIntOrNull()?.coerceIn(0, 10_000_000) ?: 0,
                        downloadDir = downloadDir.trim(), readBufferKb = readBufferKb.toIntOrNull()?.coerceIn(16, 4096) ?: 64,
                        proxyMode = proxyMode, proxyHost = proxyHost.trim(), proxyPort = proxyPort.toIntOrNull()?.coerceIn(0, 65535) ?: 0,
                        multiSourceEnabled = multiSource, slowPreemptEnabled = slowPreempt,
                        fullSha256Enabled = fullSha, downloadDebugEnabled = debugEnabled,
                        openFolderAfterDownload = openFolder, gopeedAutoStart = gopeedAuto, dhtEnabled = dht,
                        gopeedConnections = gopeedConn.toIntOrNull()?.coerceIn(1, 512) ?: 16,
                    )
                    DesktopDownloadService.saveSettings(next)
                    SnackbarController.show("下载设置已保存", SnackbarKind.Success)
                }) { Text("保存设置") }
                OutlinedButton(onClick = {
                    DesktopDownloadService.saveSettings(DownloadSettings())
                    SnackbarController.show("已恢复默认设置（重新打开页面生效）", SnackbarKind.Info)
                }) { Text("恢复默认") }
            }
        }
    }
}

@Composable
private fun SettingField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = modifier)
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun TrackersTab(scope: kotlinx.coroutines.CoroutineScope) {
    var trackers by remember { mutableStateOf(DesktopDownloadService.settings().trackers) }
    var newTracker by remember { mutableStateOf("") }
    fun persist(list: List<String>) {
        trackers = list
        val s = DesktopDownloadService.settings().copy(trackers = list)
        DesktopDownloadService.saveSettings(s)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("BT Tracker 列表（udp/http/https，最多 ${TrackerList.MAX_TRACKERS} 条）", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newTracker, { newTracker = it }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("udp://tracker.example.org:1337/announce") })
                Button(onClick = {
                    val (next, ok) = TrackerList.add(trackers, newTracker)
                    if (ok) { persist(next); newTracker = ""; SnackbarController.show("已添加 Tracker", SnackbarKind.Success) }
                    else SnackbarController.show("Tracker 非法或已存在", SnackbarKind.Error)
                }) { Text("添加") }
                OutlinedButton(onClick = { persist(TrackerList.reset()); SnackbarController.show("已恢复默认 Tracker", SnackbarKind.Info) }) { Text("重置默认") }
            }
            trackers.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { persist(TrackerList.remove(trackers, t)) }) { Text("删除") }
                }
            }
        }
    }
}

@Composable
private fun DebugTab(tasks: List<DownloadTask>, scope: kotlinx.coroutines.CoroutineScope) {
    var selectedId by remember { mutableStateOf<Long?>(null) }
    val selected = tasks.firstOrNull { it.id == selectedId } ?: tasks.firstOrNull()
    val lines = selected?.let { DownloadDebugLog.entries(it.id) }.orEmpty()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("下载调试（仅内存缓冲，敏感头/Token/签名已脱敏）", style = MaterialTheme.typography.titleMedium)
            if (tasks.isEmpty()) { Text("暂无任务"); return@Column }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tasks.take(8).forEach { t ->
                    FilterChip(selected = selected?.id == t.id, onClick = { selectedId = t.id }, label = { Text(t.fileName.take(12)) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = selected != null, onClick = {
                    val t = selected ?: return@Button
                    scope.launch {
                        val file = withContext(Dispatchers.IO) {
                            DownloadDebugLog.exportToFile(t, File(PlatformContext.dataDir, "debug_logs"), "2.0.0")
                        }
                        if (file != null) {
                            DesktopActions.openDirectory(file.parentFile.absolutePath)
                            SnackbarController.show("已导出：${file.name}", SnackbarKind.Success)
                        } else SnackbarController.show("导出失败", SnackbarKind.Error)
                    }
                }) { Text("导出当前任务日志") }
                OutlinedButton(onClick = { DownloadDebugLog.clear() }) { Text("清空缓冲") }
            }
            Text("仅展示最近 ${DownloadDebugLog.MAX_ENTRIES_PER_TASK} 条；当前 ${lines.size} 条", style = MaterialTheme.typography.bodySmall)
            Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (lines.isEmpty()) Text("（无记录：需先在设置页开启「下载调试日志」）", style = MaterialTheme.typography.bodySmall)
                lines.takeLast(200).forEach { line -> Text(line, style = MaterialTheme.typography.bodySmall) }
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
