// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — DiagnosticLog 契约实现（六模块 / 轮转 / 限流 / 脱敏 / 关闭零落盘）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../util/DiagnosticLog.kt、references/YunX/.../util/DiagnosticLog.kt
// docs/公共接口契约与工程结构.md §1.3 (DiagnosticLog 接口冻结签名)
package com.yunx.core.diagnostics

import com.yunx.core.api.DiagModule
import com.yunx.core.api.DiagnosticLog
import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.SettingsStore
import com.yunx.core.storage.Clock
import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.LogDispatcher
import com.yunx.core.storage.StorageNames

/** 支持 flush 的派发器（JVM 有界队列守护线程实现；导出 zip 前必须 flush）。 */
interface DiagnosticDispatcher : LogDispatcher { fun flush(timeoutMs: Long = 2000L) }

/**
 * 与上游一致的五条设计要点：
 * ① 关闭时一行都不写（isEnabled 先短路）；② 写入走派发器，不阻塞 UI，队列满丢弃；
 * ③ 全局限流 300 行/秒；④ 2MB×5/模块 + 总量 10MB 轮转；⑤ 时间戳在写线程格式化。
 */
class DefaultDiagnosticLog(
    private val settings: SettingsStore,
    private val files: FileAccess,
    private val clock: Clock,
    private val dispatcher: LogDispatcher,
    private val dir: String,
    private val pid: Long = -1L,
) : DiagnosticLog {
    private val rotation = DiagnosticRotation(files, dir)
    private val limiter = RateLimiter(clock)
    private val listeners = mutableListOf<(String) -> Unit>()
    private var written = 0L

    val directory: String get() = dir

    fun isEnabled(): Boolean = settings.getBoolean(SettingsKeys.DIAGNOSTIC_MODE_ENABLED)

    /** 开关动态生效：开启后下一行即写；关闭前补一条「已关闭」并 flush。 */
    fun setEnabled(value: Boolean) {
        if (value == isEnabled()) return
        if (value) {
            settings.setBoolean(SettingsKeys.DIAGNOSTIC_MODE_ENABLED, true)
            event(DiagModule.OPERATION, "diagnostic_mode_on", "诊断模式已开启 dir=$dir")
        } else {
            event(DiagModule.OPERATION, "diagnostic_mode_off", "诊断模式已关闭")
            settings.setBoolean(SettingsKeys.DIAGNOSTIC_MODE_ENABLED, false)
            flush()
        }
    }

    override fun log(module: DiagModule, tag: String, message: String, throwable: Throwable?) {
        if (!isEnabled()) return
        if (!limiter.allow()) {
            limiter.dropReportIfDue()?.let { count -> enqueue(DiagModule.OPERATION, "WARN", "diagnostic_rate_limited", "限流丢弃累计=$count 条（>300/秒）") }
            return
        }
        val level = if (throwable != null) "ERROR" else if (tag.startsWith("warn:")) "WARN" else "INFO"
        val detail = LogRedactor.oneLine(message, 600)
        val stack = throwable?.let { " | err=" + LogRedactor.oneLine(it.message ?: it.toString(), 300) }
        enqueue(module, level, tag.removePrefix("warn:"), detail + (stack ?: ""))
    }

    override fun event(module: DiagModule, tag: String, message: String) = log(module, tag, message)

    fun warn(module: DiagModule, tag: String, message: String) = log(module, "warn:$tag", message)
    fun error(module: DiagModule, tag: String, message: String, throwable: Throwable? = null) = log(module, tag, message, throwable ?: Throwable("error"))

    /** 数据库操作：table/op/耗时/行数/错误。 */
    fun db(table: String, op: String, costMs: Long, rows: Int = -1, error: String? = null) =
        log(DiagModule.DB, "db_$op", "table=$table | rows=${if (rows >= 0) rows else "?"} | cost=${costMs}ms" + (error?.let { " | err=$it" } ?: ""), error?.let { Throwable("SQL_ERROR") })

    /** 网络请求：URL 必须经 LogRedactor.url 脱敏后再传入。 */
    fun network(method: String, safeUrl: String, code: Int, costMs: Long, error: String? = null) =
        log(DiagModule.NETWORK, if (error != null) "http_error" else "http", "$method ${LogRedactor.url(safeUrl)} | code=$code | cost=${costMs}ms" + (error?.let { " | err=$it" } ?: ""))

    fun webview(tag: String, safeUrl: String? = null, summary: String? = null) =
        log(DiagModule.WEBVIEW, tag, (safeUrl?.let { "url=${LogRedactor.url(it)}" } ?: "") + (summary?.let { " | $it" } ?: ""))

    /** 观察日志行（运行日志页实时显示，不落盘）。 */
    fun observe(listener: (String) -> Unit): () -> Unit { listeners.add(listener); return { listeners.remove(listener) } }

    fun flush(timeoutMs: Long = 2000L) { (dispatcher as? DiagnosticDispatcher)?.flush(timeoutMs) }

    fun writtenLines(): Long = written
    fun droppedLines(): Long = limiter.dropped()

    /** 会话标记：有 session_start 没 session_end = 上次被硬崩带走（崩溃日志页据此提示）。 */
    fun sessionStart() { event(DiagModule.OPERATION, "diagnostic_session_start", "诊断日志已启用 dir=$dir") }
    fun sessionEnd() { event(DiagModule.OPERATION, "diagnostic_session_end", "进程正常退出"); flush(500) }

    fun logFiles(): List<String> = rotation.logFiles()

    private fun enqueue(module: DiagModule, level: String, tag: String, detail: String) {
        val time = clock.nowMillis()
        val line = "${TimeFormat.iso(time)} | $level | ${module.name.lowercase()} | pid=$pid | event=$tag | $detail"
        val safe = LogRedactor.line(line)
        dispatcher.dispatch { write(module, safe) }
    }

    private fun write(module: DiagModule, line: String) {
        val bytes = line.encodeToByteArray().size.toLong() + 1
        files.mkdirs(dir)
        rotation.apply(rotation.plan(module, bytes))
        files.appendText(rotation.moduleFile(module), line + "\n")
        written++
        listeners.toList().forEach { runCatching { it(line) } }
    }

    /** 环境快照（zip 内 environment.txt，不含任何凭证）。 */
    fun environmentSnapshot(appVersion: String, platform: String): String = buildString {
        appendLine("导出时间=${TimeFormat.iso(clock.nowMillis())}")
        appendLine("版本=$appVersion")
        appendLine("平台=$platform")
        appendLine("诊断日志目录=$dir")
        appendLine("数据库文件=${StorageNames.DB_FILE}")
        appendLine("诊断模式=${isEnabled()}")
        appendLine("已写行数=$written 限流丢弃=${limiter.dropped()}")
    }
}

/** 纯 Kotlin UTC 时间格式化（commonMain 不依赖 java.text.SimpleDateFormat）。 */
object TimeFormat {
    fun iso(millis: Long): String {
        val days = floorDiv(millis, 86_400_000L)
        val msOfDay = floorMod(millis, 86_400_000L)
        val hour = msOfDay / 3_600_000
        val minute = (msOfDay % 3_600_000) / 60_000
        val second = (msOfDay % 60_000) / 1000
        val ms = msOfDay % 1000
        val (y, m, d) = civilFromDays(days)
        return "${pad(y, 4)}-${pad(m, 2)}-${pad(d, 2)} ${pad(hour, 2)}:${pad(minute, 2)}:${pad(second, 2)}.${pad(ms, 3)}"
    }
    private fun pad(v: Long, width: Int) = v.toString().padStart(width, '0')
    private fun floorDiv(a: Long, b: Long): Long {
        var q = a / b
        if (a % b != 0L && ((a < 0) != (b < 0))) q--
        return q
    }
    private fun floorMod(a: Long, b: Long): Long = a - floorDiv(a, b) * b
    /** Howard Hinnant civil_from_days（公历，UTC）。 */
    private fun civilFromDays(z: Long): Triple<Long, Long, Long> {
        val zz = z + 719468
        val era = floorDiv(zz, 146097)
        val doe = zz - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = mp + if (mp < 10) 3 else -9
        return Triple(y + if (m <= 2) 1 else 0, m, d)
    }
}
