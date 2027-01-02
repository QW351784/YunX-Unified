// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows/JVM 诊断落盘与 zip 导出
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../util/DiagnosticLog.kt (守护线程 + 有界队列 + ZipOutputStream)
package com.yunx.core.diagnostics

import com.yunx.core.storage.ZipFactory
import com.yunx.core.storage.ZipWriter
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 有界队列守护线程派发：调用方只做一次 offer，绝不阻塞 UI；队列满直接丢并计数。 */
class JvmDiagnosticDispatcher(capacity: Int = 2000) : DiagnosticDispatcher {
    private val queue = LinkedBlockingQueue<() -> Unit>(capacity)
    private var dropped = 0L
    @Volatile private var running = true
    private val worker = Thread({
        while (running) {
            try { queue.poll(400, java.util.concurrent.TimeUnit.MILLISECONDS)?.invoke() }
            catch (_: Throwable) { /* 写日志绝不能把应用搞崩 */ }
        }
    }, "yunx-diagnostic-log").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }

    override fun dispatch(block: () -> Unit) {
        if (!queue.offer(block)) dropped++
    }
    override fun flush(timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (queue.isNotEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(20)
    }
    fun dropped(): Long = dropped
    fun close() { flush(2000); running = false }
}

/** java.util.zip 实现：导出前调用方会先 flush，保证最新日志在包里。 */
class JvmZipFactory : ZipFactory {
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
