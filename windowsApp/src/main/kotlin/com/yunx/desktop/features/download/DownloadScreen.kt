// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-4：Windows 桌面下载页（任务队列 / Gopeed 引擎 / 下载设置 / Tracker / 调试）。
package com.yunx.desktop.features.download

import com.yunx.desktop.DesktopStrings
import com.yunx.desktop.DesktopStrings.t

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

private enum class DownloadTab(val labelKey: String, val fallback: String) {
    TASKS("desktop_dl_tab_tasks", "下载任务"), ENGINE("desktop_dl_tab_engine", "Gopeed 引擎"),
    SETTINGS("desktop_dl_tab_settings", "下载设置"), TRACKERS("desktop_dl_tab_trackers", "Tracker / P2P"),
    DEBUG("desktop_dl_tab_debug", "下载调试")
}

private fun DownloadTab.label(): String = DesktopStrings.t(labelKey, fallback)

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
                        Text(t("desktop_dl_title", "下载中心"), style = MaterialTheme.typography.headlineMedium)
                        Text(DesktopStrings.f("desktop_dl_engine_line", "引擎：%1\$s · %2\$s", DesktopDownloadService.settings().engine, manager.activeSummary()),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onBack) { Text(t("desktop_dl_back_home", "返回首页")) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DownloadTab.entries.forEach { t ->
                        FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(t.label()) })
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
            Text(t("desktop_dl_input_hint", "粘贴直链 / m3u8 / 磁力 / ed2k / .torrent 路径"), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = input, onValueChange = onInput, modifier = Modifier.weight(1f),
                    singleLine = true, placeholder = { Text(t("desktop_dl_input_placeholder", "https://… 或 magnet:?xt=…")) })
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
                            SnackbarController.show(DesktopStrings.f("desktop_dl_enqueue_failed", "入队失败：%1\$s", it.message.orEmpty()), SnackbarKind.Error)
                        }
                    }
                }) { Text(t("desktop_dl_start", "开始下载")) }
            }
        }
    }
    if (tasks.isEmpty()) {
        Text(t("desktop_dl_empty_tasks", "暂无下载任务"), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        DownloadStatus.RUNNING, DownloadStatus.QUEUED -> TextButton(onClick = { manager.pause(t.id) }) { Text(t("desktop_dl_pause", "暂停")) }
                        DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELED ->
                            TextButton(onClick = { manager.resume(t.id) }) { Text(t("desktop_dl_resume", "继续")) }
                    }
                    if (t.status == DownloadStatus.COMPLETED) {
                        TextButton(onClick = {
                            val path = t.savePath.ifBlank { File(t.saveDir, t.fileName).absolutePath }
                            if (File(path).isDirectory) DesktopActions.openDirectory(path)
                            else DesktopActions.revealFile(path)
                        }) { Text(t("desktop_dl_open", "打开")) }
                    }
                    TextButton(onClick = { manager.remove(t.id) }) { Text(t("desktop_dl_remove", "移除")) }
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
            Text(t("desktop_dl_gopeed_title", "Gopeed 内核（BT / 磁力 / ed2k 分流引擎，不做种）"), style = MaterialTheme.typography.titleMedium)
            Text(DesktopStrings.f("desktop_dl_gopeed_state", "当前状态：%1\$s · 内核：%2\$s", state, if (GopeedProcessHost.isInstalled()) GopeedProcessHost.exeFile().absolutePath else t("desktop_dl_gopeed_not_installed", "未安装")),
                style = MaterialTheme.typography.bodySmall)
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        message = t("desktop_dl_gopeed_resolve", "正在解析官方最新 Release…")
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
                        }.onSuccess { DesktopGopeedHost.syncInstalledState(); state = GopeedProcessHost.state.value; message = DesktopStrings.f("desktop_dl_gopeed_installed", "内核已安装：%1\$s", it.absolutePath) }
                            .onFailure { message = DesktopStrings.f("desktop_dl_install_failed", "安装失败：%1\$s", it.message.orEmpty()) }
                        busy = false
                    }
                }) { Text(if (busy) t("desktop_dl_processing", "处理中…") else t("desktop_dl_gopeed_download", "下载 / 更新官方内核")) }

                OutlinedButton(enabled = !busy && state != GopeedProcessHost.State.RUNNING, onClick = {
                    busy = true
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) { engine.ensureStarted(downloadDir, DesktopDownloadService.settings()) }
                        }.onSuccess { state = GopeedProcessHost.state.value; message = DesktopStrings.f("desktop_dl_gopeed_started", "引擎已启动，端口 %1\$s", it) }
                            .onFailure { message = DesktopStrings.f("desktop_dl_start_failed", "启动失败：%1\$s", it.message.orEmpty()) }
                        busy = false
                    }
                }) { Text(t("desktop_dl_start_engine", "启动引擎")) }

                OutlinedButton(enabled = !busy && state == GopeedProcessHost.State.RUNNING, onClick = {
                    runCatching { engine.stop() }
                    state = GopeedProcessHost.state.value
                    message = t("desktop_dl_engine_stopped", "引擎已停止")
                }) { Text(t("desktop_dl_stop_engine", "停止引擎")) }

                OutlinedButton(enabled = !busy, onClick = {
                    val picked = DesktopActions.pickFile(listOf(t("desktop_dl_gopeed_filter", "Gopeed 内核") to "*.zip;*.exe")) ?: return@OutlinedButton
                    busy = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { engine.importLocal(File(picked)) } }
                            .onSuccess { DesktopGopeedHost.syncInstalledState(); state = GopeedProcessHost.state.value; message = DesktopStrings.f("desktop_dl_imported", "已导入：%1\$s", it.absolutePath) }
                            .onFailure { message = DesktopStrings.f("desktop_dl_import_failed", "导入失败：%1\$s", it.message.orEmpty()) }
                        busy = false
                    }
                }) { Text(t("desktop_dl_import_local", "本地导入 zip/exe")) }

                OutlinedButton(enabled = !busy && GopeedProcessHost.isInstalled(), onClick = {
                    runCatching { engine.uninstall() }
                    DesktopGopeedHost.syncInstalledState()
                    state = GopeedProcessHost.state.value
                    message = t("desktop_dl_uninstalled", "内核算已卸载（保留数据目录）")
                }) { Text(t("desktop_dl_uninstall", "卸载内核")) }
            }
            Text(DesktopStrings.f("desktop_dl_engine_log", "引擎日志：%1\$s", DesktopGopeedHost.logFile().absolutePath), style = MaterialTheme.typography.bodySmall,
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
            Text(t("desktop_dl_settings_title", "下载设置（写入契约键，与设置中心共用）"), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("builtin" to t("desktop_dl_engine_builtin", "内置引擎"), "gopeed" to t("desktop_dl_engine_gopeed", "Gopeed 引擎"), "baiduP2p" to t("desktop_dl_engine_baidup2p", "百度 P2P")).forEach { (v, l) ->
                    FilterChip(selected = engine == v, onClick = { engine = v }, label = { Text(l) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingField(t("desktop_dl_threads", "线程（1..512）"), threads, { threads = it }, Modifier.weight(1f))
                SettingField(t("desktop_dl_concurrent", "并发任务（1..16）"), maxConcurrent, { maxConcurrent = it }, Modifier.weight(1f))
                SettingField(t("desktop_dl_speed_limit", "限速 KB/s（0=不限）"), speedLimit, { speedLimit = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingField(t("desktop_dl_save_dir", "默认保存目录"), downloadDir, { downloadDir = it }, Modifier.weight(2f))
                OutlinedButton(onClick = { DesktopActions.pickDirectory()?.let { downloadDir = it } }) { Text(t("desktop_dl_choose_dir", "选择目录")) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingField(t("desktop_dl_read_buffer", "读缓冲 KB（16..4096）"), readBufferKb, { readBufferKb = it }, Modifier.weight(1f))
                SettingField(t("desktop_dl_proxy_host", "代理 host"), proxyHost, { proxyHost = it }, Modifier.weight(1f))
                SettingField(t("desktop_dl_port", "端口"), proxyPort, { proxyPort = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("direct" to t("desktop_dl_proxy_direct", "直连"), "system" to t("desktop_dl_proxy_system", "系统代理"), "manual" to t("desktop_dl_proxy_manual", "手动代理")).forEach { (v, l) ->
                    FilterChip(selected = proxyMode == v, onClick = { proxyMode = v }, label = { Text(l) })
                }
            }
            ToggleRow(t("desktop_dl_toggle_multi", "多源分片（C2）"), multiSource) { multiSource = it }
            ToggleRow(t("desktop_dl_toggle_slow", "慢连接抢占（卡住自动换连接）"), slowPreempt) { slowPreempt = it }
            ToggleRow(t("desktop_dl_toggle_sha", "完成后校验整文件 SHA-256"), fullSha) { fullSha = it }
            ToggleRow(t("desktop_dl_toggle_debug", "下载调试日志（仅内存，关闭即清空）"), debugEnabled) { debugEnabled = it }
            ToggleRow(t("desktop_dl_toggle_open", "完成后打开保存目录"), openFolder) { openFolder = it }
            ToggleRow(t("desktop_dl_toggle_auto", "启动时自动拉起 Gopeed 引擎"), gopeedAuto) { gopeedAuto = it }
            ToggleRow(t("desktop_dl_toggle_dht", "DHT 开启"), dht) { dht = it }
            SettingField(t("desktop_dl_gopeed_conn", "Gopeed 连接数（1..512）"), gopeedConn, { gopeedConn = it }, Modifier.width(260.dp))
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
                    SnackbarController.show(t("desktop_dl_settings_saved", "下载设置已保存"), SnackbarKind.Success)
                }) { Text(t("desktop_dl_save_settings", "保存设置")) }
                OutlinedButton(onClick = {
                    DesktopDownloadService.saveSettings(DownloadSettings())
                    SnackbarController.show(t("desktop_dl_restored", "已恢复默认设置（重新打开页面生效）"), SnackbarKind.Info)
                }) { Text(t("desktop_dl_restore_default", "恢复默认")) }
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
            Text(DesktopStrings.f("desktop_dl_trackers_title", "BT Tracker 列表（udp/http/https，最多 %1\$s 条）", TrackerList.MAX_TRACKERS), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newTracker, { newTracker = it }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("udp://tracker.example.org:1337/announce") })
                Button(onClick = {
                    val (next, ok) = TrackerList.add(trackers, newTracker)
                    if (ok) { persist(next); newTracker = ""; SnackbarController.show(t("desktop_dl_tracker_added", "已添加 Tracker"), SnackbarKind.Success) }
                    else SnackbarController.show(t("desktop_dl_tracker_invalid", "Tracker 非法或已存在"), SnackbarKind.Error)
                }) { Text(t("desktop_dl_add", "添加")) }
                OutlinedButton(onClick = { persist(TrackerList.reset()); SnackbarController.show(t("desktop_dl_tracker_reset", "已恢复默认 Tracker"), SnackbarKind.Info) }) { Text(t("desktop_dl_reset_default", "重置默认")) }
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
            Text(t("desktop_dl_debug_title", "下载调试（仅内存缓冲，敏感头/Token/签名已脱敏）"), style = MaterialTheme.typography.titleMedium)
            if (tasks.isEmpty()) { Text(t("desktop_dl_no_tasks", "暂无任务")); return@Column }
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
                            SnackbarController.show(DesktopStrings.f("desktop_dl_exported", "已导出：%1\$s", file.name), SnackbarKind.Success)
                        } else SnackbarController.show(t("desktop_dl_export_failed", "导出失败"), SnackbarKind.Error)
                    }
                }) { Text(t("desktop_dl_export_log", "导出当前任务日志")) }
                OutlinedButton(onClick = { DownloadDebugLog.clear() }) { Text(t("desktop_dl_clear_buffer", "清空缓冲")) }
            }
            Text(DesktopStrings.f("desktop_dl_debug_count", "仅展示最近 %1\$s 条；当前 %2\$s 条", DownloadDebugLog.MAX_ENTRIES_PER_TASK, lines.size), style = MaterialTheme.typography.bodySmall)
            Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (lines.isEmpty()) Text(t("desktop_dl_debug_empty", "（无记录：需先在设置页开启「下载调试日志」）"), style = MaterialTheme.typography.bodySmall)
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
