// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Android 诊断落盘与 zip 导出
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../util/DiagnosticLog.kt、LogExporter.kt
package com.yunx.core.diagnostics

import com.yunx.core.storage.ZipFactory
import com.yunx.core.storage.ZipWriter
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Android 端 zip 导出（诊断日志目录在应用私有 filesDir 下）。 */
class AndroidZipFactory : ZipFactory {
    override fun create(path: String): ZipWriter? = runCatching {
        val file = File(path)
        file.parentFile?.mkdirs()
        val zip = ZipOutputStream(BufferedOutputStream(FileOutputStream(file)))
        object : ZipWriter {
            override fun put(entryName: String, content: ByteArray) {
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(content)
                zip.closeEntry()
            }
            override fun finish() { zip.close() }
        }
    }.getOrNull()
}

/** Android 端用 HandlerThread 派发；主线程只投递，不阻塞 UI。 */
class AndroidDiagnosticDispatcher(private val handler: (() -> Unit) -> Unit) : DiagnosticDispatcher {
    override fun dispatch(block: () -> Unit) { handler(block) }
    override fun flush(timeoutMs: Long) { /* Handler 队列按序执行，落盘由调用方 flush 保证 */ }
}
