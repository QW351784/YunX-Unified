// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 运行日志 / 崩溃日志页状态
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../ui/screens/SettingsScreen.kt (导出日志入口)
// references/yunx_flutter/lib/features/settings/log_page.dart
// references/YunX-Desktop/.../ui/screens/SettingsScreen.kt (开发调试入口)
package com.yunx.core.diagnostics

import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.StorageNames

/** 运行日志页 / 崩溃日志页共用状态；两端 UI 直接消费。 */
class DiagnosticLogViewModel(
    private val files: FileAccess,
    private val log: DefaultDiagnosticLog,
    private val exporter: DiagnosticZipExporter,
    private val appFilesDir: String,
) {
    /** 近 N 行运行日志（已脱敏后再展示一次，防止旧日志里混入明文）。 */
    fun recentLines(limit: Int = 500): List<String> {
        val text = files.readText("$appFilesDir/${StorageNames.APP_LOG}").orEmpty()
        val lines = text.lines().filter { it.isNotBlank() }
        return lines.takeLast(limit).map { LogRedactor.line(it) }
    }

    /** 崩溃留痕列表（hs_err_pid* / replay_pid*）；有 start 没 end 视为上次硬崩。 */
    fun crashEntries(): List<String> = files.list("$appFilesDir/${StorageNames.CRASH_DIR}")
        .filter { !it.isDirectory && (it.name.startsWith("hs_err_pid") || it.name.startsWith("replay_pid")) }
        .map { it.name }.sorted()

    fun hasUncleanShutdown(): Boolean {
        val op = "${log.directory}/operation.log"
        val text = files.readText(op).orEmpty()
        val starts = text.count { it == '\n' } // 行数近似，仅用于提示
        val lastSessionEnd = text.substringAfterLast("diagnostic_session_end", "")
        return starts > 0 && lastSessionEnd.isEmpty()
    }

    fun moduleSummary(): Map<String, Long> = log.logFiles().associate { path ->
        path.substringAfterLast('/').substringBefore(".log") to files.size(path)
    }

    fun exportZip(): DiagnosticExport? = exporter.export()
    fun exportRunLog(): String? = exporter.exportRunLog()
    fun clear(): Boolean = exporter.clearRunLog()

    /** 诊断模式开关（设置页长按「关于云析」进入的开发调试入口）。 */
    fun toggleDiagnosticMode(enabled: Boolean) = log.setEnabled(enabled)
    fun diagnosticModeEnabled(): Boolean = log.isEnabled()
}
