// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows 桌面端 日志 / 诊断 / 认证备份页
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/yunx_flutter/lib/features/settings/log_page.dart、auth_backup_dialogs.dart
// references/YunX-Desktop/.../ui/screens/SettingsScreen.kt (开发调试入口)
package com.yunx.desktop.features.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.settings.YunXServices

/** 运行日志 / 崩溃日志页 + 诊断模式开关 + zip 导出 / 清空。 */
@Composable
fun LogDiagnosticsScreen(services: YunXServices) {
    val vm = services.logViewModel
    var showCrash by remember { mutableStateOf(false) }
    val lines = if (showCrash) vm.crashEntries() else vm.recentLines()
    Column {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(services.strings["settings_diagnostic_mode"])
                Text(services.strings["diagnostics_disabled"], style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = vm.diagnosticModeEnabled(), onCheckedChange = vm::toggleDiagnosticMode)
        }
        Row(Modifier.padding(horizontal = 16.dp)) {
            Button({ vm.exportZip() }) { Text(services.strings["diagnostics_export_zip"]) }
            Button({ vm.exportRunLog() }) { Text(services.strings["settings_export_log"]) }
            Button({ vm.clear() }) { Text(services.strings["diagnostics_clear"]) }
            Button({ showCrash = !showCrash }) { Text(services.strings["diagnostics_crash_log"]) }
        }
        vm.moduleSummary().forEach { (module, size) ->
            Text("$module: $size B", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn { items(lines) { line -> Text(line, Modifier.padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall) } }
    }
}

/** 认证备份导入导出（口令 ≥8 位，.yunx 由 AI-1 的 AuthBackupManager 处理）。 */
@Composable
fun AuthBackupScreen(services: YunXServices) {
    var passphrase by remember { mutableStateOf("") }
    var state by remember { mutableStateOf<com.yunx.core.settings.BackupUiState?>(null) }
    val coordinator = services.authBackup
    Column(Modifier.padding(16.dp)) {
        Text(services.strings["settings_auth_backup"], style = MaterialTheme.typography.titleLarge)
        Button(onClick = { state = coordinator?.export(passphrase) }) { Text(services.strings["settings_export_log"]) }
        state?.message?.let { Text(it) }
        if (coordinator == null) Text("认证备份接口未接入（由 AI-1 提供）", style = MaterialTheme.typography.bodySmall)
    }
}
