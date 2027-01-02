// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 诊断包 zip 导出
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../util/DiagnosticLog.kt (exportZip / harvestJvmCrashLogs / environmentSnapshot)
// references/YunX-Desktop/.../util/LogExporter.kt
package com.yunx.core.diagnostics

import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.ZipFactory
import com.yunx.core.storage.StorageNames

/** 导出结果：路径 + 条目名清单（供日志页与单测断言）。 */
data class DiagnosticExport(val path: String, val entries: List<String>)

/**
 * 先 flush 再打包：分模块诊断日志 + 运行日志/备份 + JCEF 日志 + 崩溃留痕 + environment.txt。
 * 「启动几秒后进程自己消失」这类问题靠 JVM 崩溃留痕定位，所以崩溃目录必须进包。
 */
class DiagnosticZipExporter(
    private val files: FileAccess,
    private val zipFactory: ZipFactory,
    private val log: DefaultDiagnosticLog,
    private val outputDir: String,
    private val appFilesDir: String,
    private val appVersion: String,
    private val platform: String,
    private val clock: com.yunx.core.storage.Clock,
) {
    /** @return 失败返回 null（磁盘不可写等），绝不抛给 UI。 */
    fun export(): DiagnosticExport? = runCatching {
        log.flush(3000)
        files.mkdirs(outputDir)
        val stamp = TimeFormat.iso(clock.nowMillis()).replace("-", "").replace(":", "").replace(" ", "_").replace(".", "")
        val path = "$outputDir/yunx_diagnostic_logs_${stamp}_${log.writtenLines()}.zip"
        val writer = zipFactory.create(path) ?: return null
        val entries = mutableListOf<String>()
        log.logFiles().forEach { file ->
            val name = file.substringAfterLast('/')
            val bytes = files.readBytes(file) ?: return@forEach
            writer.put(name, bytes)
            entries.add(name)
        }
        listOf(
            "app/${StorageNames.APP_LOG}" to "$appFilesDir/${StorageNames.APP_LOG}",
            "app/${StorageNames.APP_LOG_BACKUP}" to "$appFilesDir/${StorageNames.APP_LOG_BACKUP}",
            "app/jcef.log" to "$appFilesDir/jcef.log",
        ).forEach { (name, source) ->
            val bytes = files.readBytes(source) ?: return@forEach
            writer.put(name, bytes)
            entries.add(name)
        }
        files.list("$appFilesDir/${StorageNames.CRASH_DIR}").filter { !it.isDirectory }.forEach { entry ->
            val bytes = files.readBytes(entry.path) ?: return@forEach
            writer.put("crash/${entry.name}", bytes)
            entries.add("crash/${entry.name}")
        }
        writer.put("environment.txt", log.environmentSnapshot(appVersion, platform).encodeToByteArray())
        entries.add("environment.txt")
        writer.finish()
        DiagnosticExport(path, entries)
    }.getOrNull()

    /** 运行日志快照（不压缩，供「导出日志」按钮直接给文件）。 */
    fun exportRunLog(): String? = runCatching {
        files.mkdirs(outputDir)
        val target = "$outputDir/yunx_run_${log.writtenLines()}.txt"
        val header = "YunX-Unified 运行日志\n" + log.environmentSnapshot(appVersion, platform) + "========================================\n"
        val body = files.readText("$appFilesDir/${StorageNames.APP_LOG}").orEmpty()
        files.writeText(target, header + body)
        target
    }.getOrNull()

    /** 清空运行日志（当前文件 + 上一轮备份）。 */
    fun clearRunLog(): Boolean = runCatching {
        files.writeText("$appFilesDir/${StorageNames.APP_LOG}", "")
        files.delete("$appFilesDir/${StorageNames.APP_LOG_BACKUP}")
        true
    }.getOrDefault(false)
}
