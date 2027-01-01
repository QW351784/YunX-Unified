/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 下载调试事件流（按任务，仅内存）：
 * - 关闭即清空（[setEnabled] false → [clear]），关闭时 [record] 零开销不落盘；
 * - 单任务最多 2000 条、最多 50 个任务（超出丢最早的）；
 * - [detail] 入账前统一脱敏：[redactLine] 抹掉 Cookie/Authorization/Token/签名参数/本地路径中的敏感串，
 *   保证敏感请求头不进入调试日志与导出文件。
 */
object DownloadDebugLog {
    const val MAX_ENTRIES_PER_TASK = 2000
    const val MAX_TASKS = 50

    private val enabled = AtomicBoolean(false)
    private val lock = Any()
    private val logs = HashMap<Long, ArrayDeque<String>>()
    private val seqs = HashMap<Long, Int>()
    private val order = ArrayDeque<Long>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    fun isEnabled(): Boolean = enabled.get()

    fun setEnabled(value: Boolean) {
        enabled.set(value)
        if (!value) clear()
    }

    fun clear() = synchronized(lock) {
        logs.clear(); seqs.clear(); order.clear()
    }

    fun record(taskId: Long, node: String, detail: String = "") {
        if (!enabled.get()) return
        val safeNode = redactLine(node)
        val safeDetail = redactLine(detail)
        synchronized(lock) {
            val seq = (seqs[taskId] ?: 0) + 1
            seqs[taskId] = seq
            val stamp = timeFormat.format(Date())
            val head = "#$seq $stamp | $safeNode"
            val line = if (safeDetail.isBlank()) head else "$head | $safeDetail"
            val deque = logs[taskId] ?: ArrayDeque<String>().also {
                logs[taskId] = it
                order.addLast(taskId)
                while (order.size > MAX_TASKS) {
                    val oldest = order.removeFirst()
                    logs.remove(oldest); seqs.remove(oldest)
                }
            }
            deque.addLast(line)
            while (deque.size > MAX_ENTRIES_PER_TASK) deque.removeFirst()
        }
    }

    fun entries(taskId: Long): List<String> = synchronized(lock) { logs[taskId]?.toList() ?: emptyList() }

    fun taskIds(): List<Long> = synchronized(lock) { order.toList() }

    fun drop(taskId: Long) = synchronized(lock) {
        logs.remove(taskId); seqs.remove(taskId); order.remove(taskId)
    }

    /** 导出一个任务的完整调试文本（直链脱敏、请求头只写键名不写值）。 */
    fun buildExportText(task: DownloadTask, appVersion: String = ""): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return buildString {
            appendLine("云析 YunX 下载调试日志")
            appendLine("导出时间：${sdf.format(Date())}")
            if (appVersion.isNotBlank()) appendLine("应用版本：$appVersion")
            appendLine("系统：${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")})")
            appendLine("Java：${System.getProperty("java.version")}")
            appendLine()
            appendLine("========== 任务信息 ==========")
            appendLine("任务 id：${task.id}")
            appendLine("文件名：${task.fileName}")
            appendLine("状态：${DownloadStatus.text(task.status)}")
            appendLine("平台：${task.platform.ifBlank { "-" }}")
            appendLine("类型：${task.kind} · 引擎：${task.engine}")
            appendLine("总大小：${task.totalSize} 字节")
            appendLine("已下载：${task.downloadedSize} 字节")
            appendLine("平均速度：${task.speed} B/s")
            appendLine("分片：${task.doneChunks}/${task.chunkCount}")
            appendLine("直链：${redactUrl(task.url)}")
            appendLine("备用链数量：${task.fallbackUrls.size} · 额外源：${task.mirrors.size}")
            appendLine("请求头键：${task.headers.keys.sorted().joinToString(",").ifBlank { "-" }}（值已隐藏）")
            appendLine("保存路径：${redactPath(task.savePath.ifBlank { "-" })}")
            if (task.errorMsg.isNotBlank()) appendLine("失败原因：${redactLine(task.errorMsg)}")
            appendLine()
            appendLine("========== 事件流（主要变更节点 / 错误节点）==========")
            val list = entries(task.id)
            if (list.isEmpty()) appendLine("（无：任务创建时「下载调试」未开启）") else list.forEach { appendLine(it) }
        }
    }

    fun exportToFile(task: DownloadTask, dir: File, appVersion: String = ""): File? = runCatching {
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val file = File(dir, "yunx_download_debug_${task.id}_$stamp.txt")
        file.writeText(buildExportText(task, appVersion))
        file
    }.getOrNull()

    // ---------- 脱敏 ----------

    private val SENSITIVE_HEADER = Regex(
        """(?i)\b(authorization|proxy-authorization|cookie|set-cookie|x-api-key|x-auth-token|token|access_token|refresh_token|password|passwd|secret)\b\s*[:=]\s*([^\r\n;,&]+)"""
    )
    private val URL_SECRET_PARAM = Regex(
        """(?i)([?&](?:token|access_token|auth|key|sign|signature|sig|expires|deadline|nonce|password|pwd|pwd_id|passcode|secret|s=|r=)[^=]*=)([^&#\s]+)"""
    )
    private val BEARER = Regex("""(?i)\b(Bearer|Basic|OAuth)\s+[A-Za-z0-9._~+/=-]{6,}""")
    private val PATH_SECRET = Regex("""(?i)([\\/](?:Users|home|Documents and Settings)[\\/][^\\/\s]+)""")

    /** 单行脱敏：敏感头/Token/签名参数一律替换为 `***`。 */
    fun redactLine(text: String): String {
        var out = SENSITIVE_HEADER.replace(text) { "${it.groupValues[1]}: ***" }
        out = URL_SECRET_PARAM.replace(out) { "${it.groupValues[1]}***" }
        out = BEARER.replace(out) { "${it.groupValues[1]} ***" }
        out = PATH_SECRET.replace(out) { "…" }
        return out
    }

    /** URL 脱敏：只保留 scheme://host/path，查询串中敏感参数打码，其余参数保留可读。 */
    fun redactUrl(url: String): String {
        if (url.isBlank()) return "-"
        val q = url.indexOf('?')
        if (q < 0) return url.substringBefore('#')
        val base = url.substring(0, q)
        val query = url.substring(q + 1).substringBefore('#')
        val cleaned = query.split('&').joinToString("&") { part ->
            val kv = part.split('=', limit = 2)
            if (kv.size == 2 && kv[0].lowercase() in SENSITIVE_QUERY_KEYS) "${kv[0]}=***" else part
        }
        return "$base?$cleaned"
    }

    private val SENSITIVE_QUERY_KEYS = setOf(
        "token", "access_token", "refresh_token", "auth", "key", "sign", "signature", "sig",
        "expires", "deadline", "nonce", "password", "pwd", "passcode", "secret", "cookie",
        "authorization", "awsaccesskeyid", "x-amz-signature", "x-amz-credential",
    )

    fun redactPath(path: String): String = PATH_SECRET.replace(path) { "…" }
}
