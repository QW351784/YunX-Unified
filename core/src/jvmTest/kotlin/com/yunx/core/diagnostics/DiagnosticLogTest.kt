// YunX-Unified (云析) · AGPL-3.0-or-later · AI-5 回归用例
// 六模块诊断：脱敏 / 关闭零落盘 / 限流 300 行每秒 / 2MB×5 轮转 / 10MB 总量 / zip 导出
package com.yunx.core.diagnostics

import com.yunx.core.api.DiagModule
import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.SetResult
import com.yunx.core.settings.ValidatingSettingsStore
import com.yunx.core.storage.DirectLogDispatcher
import com.yunx.core.storage.InMemoryFileAccess
import com.yunx.core.storage.InMemoryKeyValueStorage
import com.yunx.core.storage.MutableClock
import com.yunx.core.storage.ZipFactory
import com.yunx.core.storage.ZipWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class FakeZipFactory : ZipFactory {
    val entries = LinkedHashMap<String, ByteArray>()
    var finished = false
    override fun create(path: String): ZipWriter = object : ZipWriter {
        override fun put(entryName: String, content: ByteArray) { entries[entryName] = content }
        override fun finish() { finished = true }
    }
}

private fun fixture(
    keyValues: Map<String, String> = emptyMap(),
    files: Map<String, String> = emptyMap(),
): Triple<DefaultDiagnosticLog, InMemoryFileAccess, MutableClock> {
    val clock = MutableClock()
    val fileAccess = InMemoryFileAccess(files, clock)
    val storage = InMemoryKeyValueStorage(keyValues)
    val store = ValidatingSettingsStore(storage)
    val log = DefaultDiagnosticLog(store, fileAccess, clock, DirectLogDispatcher, "/data/diagnostic_logs", 4242L)
    return Triple(log, fileAccess, clock)
}

class DiagnosticLogTest {
    @Test
    fun `upstream redactor cases still pass`() {
        assertEquals("https://cdn.example:8443", LogRedactor.url("https://user:pass@cdn.example:8443/private/a?sign=secret#token"))
        assertEquals("<relative-url>", LogRedactor.url("segment.ts?token=secret"))
        assertEquals("<none>", LogRedactor.url(null))
        val line = LogRedactor.line("download https://cdn.example/private.bin?sign=url-secret Cookie=session-secret access_token=jwt-secret")
        assertEquals("download https://cdn.example Cookie=<redacted> access_token=<redacted>", line)
        assertEquals("request Authorization: <redacted> code=200", LogRedactor.line("request Authorization: Bearer jwt-secret code=200"))
        assertEquals("authorization=<redacted>", LogRedactor.line("authorization=Basic dXNlcjpwYXNz"))
        assertEquals("baidu-p2p://<redacted>", LogRedactor.url("baidu-p2p://snapshot/secret"))
        assertEquals("snapshot=<redacted>", LogRedactor.line("snapshot=ABCDEFG"))
    }

    @Test
    fun `disabled mode writes zero bytes`() {
        val (log, files, _) = fixture()
        log.event(DiagModule.DB, "db_open", "数据库已打开")
        log.event(DiagModule.NETWORK, "http", "GET https://example.com/a?token=abc")
        assertEquals(0L, log.writtenLines())
        assertEquals(emptyMap(), files.dump())
        assertFalse(log.isEnabled())
    }

    @Test
    fun `enabling writes six redacted module files`() {
        val (log, files, _) = fixture()
        log.setEnabled(true)
        DiagModule.values().forEach { log.event(it, "probe", "GET https://cdn.example/private?sign=abc Cookie=secret") }
        assertTrue(log.isEnabled())
        assertEquals(7L, log.writtenLines()) // 含 1 行「诊断模式已开启」
        val dump = files.dump()
        assertEquals(6, dump.size)
        assertTrue(dump.keys.all { it.startsWith("/data/diagnostic_logs/") })
        assertTrue(dump.values.all { !it.contains("secret") && !it.contains("abc") })
        assertTrue(dump.values.all { it.contains("pid=4242") })
        assertTrue(dump["/data/diagnostic_logs/db.log"]!!.contains("| db |"))
    }

    @Test
    fun `rate limiter caps at 300 lines per second`() {
        val (log, _, _) = fixture(mapOf(SettingsKeys.DIAGNOSTIC_MODE_ENABLED to "true"))
        repeat(400) { i -> log.event(DiagModule.DOWNLOAD, "chunk_done", "index=$i") }
        assertEquals(301L, log.writtenLines()) // 300 行配额 + 1 行限流丢弃告警
        assertEquals(100L, log.droppedLines())
    }

    @Test
    fun `helpers redact url and mark error level`() {
        val (log, files, _) = fixture(mapOf(SettingsKeys.DIAGNOSTIC_MODE_ENABLED to "true"))
        log.network("GET", "https://api.example.com/v1/x?token=raw", 206, 12)
        log.db("settings", "select", 3, 5)
        log.webview("page_started", "https://login.example.com/path?code=secret")
        log.error(DiagModule.CRYPTO, "decrypt_failed", "purpose=quark.cookie", Throwable("boom"))
        val text = files.dump().values.joinToString("\n")
        assertFalse(text.contains("raw"))
        assertFalse(text.contains("secret"))
        assertTrue(text.contains("https://api.example.com"))
        assertTrue(text.contains("ERROR"))
        assertTrue(text.contains("db_select"))
    }

    @Test
    fun `rotation keeps max 5 files per module and 10MB total`() {
        val clock = MutableClock()
        val files = InMemoryFileAccess(emptyMap(), clock)
        files.mkdirs("/diag")
        val rotation = DiagnosticRotation(files, "/diag", maxFileBytes = 100L, maxFilesPerModule = 3, maxTotalBytes = 400L)
        repeat(30) { i ->
            val line = "line-$i " + "x".repeat(40) + "\n"
            rotation.apply(rotation.plan(DiagModule.DOWNLOAD, line.encodeToByteArray().size.toLong() + 1))
            files.appendText(rotation.moduleFile(DiagModule.DOWNLOAD), line)
        }
        val logs = files.list("/diag").filter { it.name.endsWith(".log") }
        assertTrue(logs.size <= 3, "每模块最多 3 份，实际 ${logs.size}")
        assertTrue(logs.sumOf { it.sizeBytes } <= 400L, "总量不超过 400B")
    }

    @Test
    fun `rate limiter window resets after one second`() {
        val clock = MutableClock()
        val limiter = RateLimiter(clock, maxPerSecond = 3)
        assertTrue(limiter.allow()); assertTrue(limiter.allow()); assertTrue(limiter.allow())
        assertFalse(limiter.allow())
        clock.advance(1001)
        assertTrue(limiter.allow())
        assertEquals(1L, limiter.dropped())
        assertNotNull(limiter.dropReportIfDue())
    }

    @Test
    fun `zip export contains module logs run log crash log and environment`() {
        val clock = MutableClock()
        val files = InMemoryFileAccess(
            mapOf(
                "/files/yunx-unified.log" to "run log",
                "/files/jvm-crash/hs_err_pid1.log" to "fatal error",
            ), clock,
        )
        val store = ValidatingSettingsStore(InMemoryKeyValueStorage(mapOf(SettingsKeys.DIAGNOSTIC_MODE_ENABLED to "true")))
        val log = DefaultDiagnosticLog(store, files, clock, DirectLogDispatcher, "/data/diagnostic_logs", 42L)
        log.event(DiagModule.OPERATION, "startup", "应用启动")
        val zip = FakeZipFactory()
        val exporter = DiagnosticZipExporter(files, zip, log, "/cache/logs", "/files", "1.0.0", "jvm", clock)
        val result = exporter.export()
        assertNotNull(result)
        assertTrue(result.entries.contains("operation.log"))
        assertTrue(result.entries.contains("app/yunx-unified.log"))
        assertTrue(result.entries.contains("crash/hs_err_pid1.log"))
        assertTrue(result.entries.contains("environment.txt"))
        assertTrue(zip.finished)
        assertFalse(String(zip.entries["environment.txt"]!!).contains("secret"))
        val vm = DiagnosticLogViewModel(files, log, exporter, "/files")
        assertEquals(listOf("hs_err_pid1.log"), vm.crashEntries())
        assertEquals(listOf("run log"), vm.recentLines().map { LogRedactor.line(it) })
        assertTrue(vm.moduleSummary().containsKey("operation"))
        assertEquals(SetResult.OK, store.set(SettingsKeys.DIAGNOSTIC_MODE_ENABLED, "false"))
    }

    @Test
    fun `time format is readable UTC`() {
        assertEquals("1970-01-01 00:00:00.000", TimeFormat.iso(0))
        assertEquals("2026-01-01 00:00:00.000", TimeFormat.iso(1767225600000L))
    }
}
