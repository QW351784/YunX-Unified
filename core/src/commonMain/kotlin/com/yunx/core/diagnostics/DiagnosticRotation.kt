// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 诊断日志轮转
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../util/DiagnosticLog.kt (2MB×5/模块、总量 10MB)
package com.yunx.core.diagnostics

import com.yunx.core.api.DiagModule
import com.yunx.core.storage.FileAccess

/** 轮转动作，便于单测断言（不直接依赖文件系统实现）。 */
data class RotationPlan(val rotateModule: String? = null, val deleteFiles: List<String> = emptyList())

/**
 * 轮转策略：
 * ① 单文件 2MB；每个模块最多 5 个文件（xxx.log + xxx.1.log…xxx.4.log），模块各管各的；
 * ② 目录总大小 10MB，超出时按 lastModified 从旧到新删（文件名排序不可靠）；
 * ③ 估算时把即将写入的一行字节数算进去，避免写完才发现超上限。
 */
class DiagnosticRotation(
    private val files: FileAccess,
    private val dir: String,
    private val maxFileBytes: Long = 2L * 1024 * 1024,
    private val maxFilesPerModule: Int = 5,
    private val maxTotalBytes: Long = 10L * 1024 * 1024,
) {
    fun moduleFile(module: DiagModule): String = "$dir/${module.name.lowercase()}.log"
    fun rotatedFile(module: DiagModule, index: Int): String = "$dir/${module.name.lowercase()}.$index.log"

    /** 计算本次写入前需要执行的轮转/清理动作。 */
    fun plan(module: DiagModule, incomingBytes: Long): RotationPlan {
        val current = moduleFile(module)
        val needRotate = files.size(current) + incomingBytes > maxFileBytes
        val entries = files.list(dir).filter { !it.isDirectory && it.name.endsWith(".log") }
        val projected = entries.sumOf { it.sizeBytes } + incomingBytes +
            if (needRotate) files.size(current) else 0L
        val deletions = mutableListOf<String>()
        if (projected > maxTotalBytes) {
            var excess = projected - maxTotalBytes
            entries.sortedBy { it.lastModified }.forEach { entry ->
                if (excess <= 0) return@forEach
                deletions.add(entry.path)
                excess -= entry.sizeBytes
            }
        }
        return RotationPlan(if (needRotate) module.name.lowercase() else null, deletions)
    }

    /** 执行轮转与总量清理；关闭 writers 的钩子由调用方（DefaultDiagnosticLog）处理。 */
    fun apply(plan: RotationPlan) {
        val module = plan.rotateModule
        if (module != null) {
            for (i in maxFilesPerModule - 1 downTo 1) {
                val from = if (i == 1) "$dir/$module.log" else "$dir/$module.${i - 1}.log"
                val to = "$dir/$module.$i.log"
                if (!files.isFile(from)) continue
                files.delete(to)
                files.move(from, to)
            }
        }
        plan.deleteFiles.forEach { files.delete(it) }
    }

    /** 目录内全部日志文件（zip 导出与日志页共用）。 */
    fun logFiles(): List<String> = files.list(dir).filter { !it.isDirectory && it.name.endsWith(".log") }.map { it.path }.sorted()
}
