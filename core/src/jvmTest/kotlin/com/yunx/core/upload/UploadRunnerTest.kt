// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 回归用例
// 批量上传编排（进度节流 / 取消 / 异常收敛）+ ChunkedUploadIo 区间摘要与分块续传。
package com.yunx.core.upload

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UploadRunnerTest {
    private fun sources(vararg names: String) = names.map { BytesUploadSource("mem:///$it", it, ByteArray(16) { 7 }) }

    private fun ioFor(token: UploadCancelToken, src: UploadSource, progress: (UploadPhase, Long) -> Unit): UploadIo =
        object : UploadIo {
            override val source = src
            override val token = token
            override fun progress(phase: UploadPhase, sent: Long) = progress(phase, sent)
            override fun digestBytes(algorithm: String, start: Long, end: Long): ByteArray =
                java.security.MessageDigest.getInstance(algorithm).digest(src.readRange(start, (end - start).toInt()))
            override fun send(request: UploadRequest): UploadResponse = UploadResponse(200)
            override fun cancel() = token.cancel()
        }

    @Test fun `多选串行上传成功并上报阶段进度`() {
        val seen = mutableListOf<UploadProgress>()
        var outcome: UploadOutcome? = null
        var time = 0L
        val runner = UploadRunner(UploadClock { time }, { seen += it?.let { listOf(it) }.orEmpty() }) { outcome = it }
        val result = runner.run(sources("a", "b"), { src, cb -> ioFor(UploadCancelToken(), src, cb) }) { io, src ->
            io.progress(UploadPhase.PREPARING, 0)
            time += 200
            io.progress(UploadPhase.UPLOADING, 8)
            UploadResult.success(src.name)
        }
        assertEquals(UploadOutcome(2, 0, false, null), result)
        assertEquals(result, outcome)
        assertEquals(4, seen.size) // 每个文件 preparing + uploading
        assertEquals(listOf(1, 1, 2, 2), seen.map { it.index })
        assertEquals(0.5f, seen[1].fraction)
        assertFalse(runner.isRunning)
    }

    @Test fun `进度节流 120ms 内不重复刷新但阶段变化立刻刷新`() {
        val seen = mutableListOf<UploadProgress>()
        var time = 0L
        val runner = UploadRunner(clock = UploadClock { time }, onProgress = { p -> p?.let { seen.add(it) } })
        runner.run(sources("a"), { src, cb -> ioFor(UploadCancelToken(), src, cb) }) { io, _ ->
            io.progress(UploadPhase.PREPARING, 0)
            io.progress(UploadPhase.UPLOADING, 1)
            time += 10; io.progress(UploadPhase.UPLOADING, 2)
            time += 10; io.progress(UploadPhase.UPLOADING, 3)
            time += 200; io.progress(UploadPhase.UPLOADING, 4)
            io.progress(UploadPhase.FINISHING, 16)
            UploadResult.success()
        }
        assertEquals(4, seen.size) // preparing / uploading@1 / uploading@4 / finishing
        assertEquals(UploadRunner.PROGRESS_INTERVAL_MS, 120L)
    }

    @Test fun `取消令牌打断在飞 IO 且结果标记 cancelled`() {
        val seen = mutableListOf<UploadProgress?>()
        val runner = UploadRunner(onProgress = { seen += it })
        val tokens = mutableListOf<UploadCancelToken>()
        val result = runner.run(sources("a", "b"), { src, cb ->
            val token = UploadCancelToken(); tokens += token; ioFor(token, src, cb)
        }) { io, src ->
            if (src.name == "a") { runner.cancel(); io.token.throwIfCancelled() }
            UploadResult.success()
        }
        assertTrue(result.cancelled)
        assertEquals(1, tokens.size)
        assertEquals(0, result.uploaded)
        assertEquals(null, seen.last())
    }

    @Test fun `单文件失败停止后续并收敛错误`() {
        val runner = UploadRunner()
        val result = runner.run(sources("a", "b"), { src, cb -> ioFor(UploadCancelToken(), src, cb) }) { _, src ->
            if (src.name == "a") throw UploadException("网络断了") else UploadResult.success()
        }
        assertEquals(0, result.uploaded)
        assertEquals(1, result.failed)
        assertTrue(result.error!!.contains("网络断了"))
        val failed = runner.run(sources("a"), { src, cb -> ioFor(UploadCancelToken(), src, cb) }) { _, _ -> UploadResult.failure("403") }
        assertEquals("403", failed.error)
    }

    @Test fun `ChunkedUploadIo 区间摘要与 gcid 与全文件 SHA256 一致`() {
        val src = BytesUploadSource("mem:///big", "big", ByteArray(20 * 1024 * 1024) { (it % 251).toByte() })
        val io = ChunkedUploadIo(src, UploadHttpSender { UploadResponse(200, mapOf("ETag" to "\"etag\"")) })
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest(src.readRange(0, src.size.toInt()))
        assertEquals(UploadSigning.hex(expected), io.digestHex("SHA-256"))
        val plan = UploadPlan.chunk(src.size)
        assertEquals(UploadSigning.gcid(plan.parts.map { io.digestBytes("SHA-1", it.start, it.end) }), io.gcid(plan))
    }

    @Test fun `分块上传支持续传且 ETag 进入合并 XML`() {
        val src = BytesUploadSource("mem:///f", "f", ByteArray(20 * 1024 * 1024))
        val sent = mutableListOf<Int>()
        val io = ChunkedUploadIo(src, UploadHttpSender { req ->
            sent += req.headers["x-part"]!!.toInt()
            UploadResponse(200, mapOf("ETag" to "\"e${req.headers["x-part"]}\""))
        })
        val plan = UploadPlan.chunk(src.size)
        val initial = UploadResumeState("up-1", listOf(plan.parts[0].copy(etag = "e1")), UploadPlan.fingerprint(src))
        val state = io.runChunks(plan, initial) { part ->
            UploadRequest("https://upload/part", headers = mapOf("x-part" to part.number.toString()), body = src.readRange(part.start, part.length.toInt()))
        }
        assertEquals(listOf(2, 3), sent, "已完成分块应跳过")
        assertEquals(listOf("e1", "e2", "e3"), state.completed.map { it.etag })
        assertTrue(io.completeXml(state).contains("<PartNumber>3</PartNumber>"))
        assertEquals(3, Regex("<PartNumber>").findAll(io.completeXml(state)).count())
    }

    @Test fun `分片失败与取消都收敛成 UploadException`() {
        val src = BytesUploadSource("mem:///f", "f", ByteArray(20 * 1024 * 1024))
        val failing = ChunkedUploadIo(src, UploadHttpSender { UploadResponse(403, body = "<Error>AccessDenied</Error>") })
        assertFailsWith<UploadException> {
            failing.runChunks(UploadPlan.chunk(src.size)) { UploadRequest("https://x") }
        }
        val token = UploadCancelToken()
        val cancelling = ChunkedUploadIo(src, UploadHttpSender { UploadResponse(200) }, token = token)
        token.cancel()
        assertFailsWith<UploadException> { cancelling.progress(UploadPhase.UPLOADING, 1) }
        assertFalse(UploadRequest("https://x?token=SECRET", headers = mapOf("Authorization" to "Bearer SECRET")).safeLog().contains("SECRET"))
    }
}
