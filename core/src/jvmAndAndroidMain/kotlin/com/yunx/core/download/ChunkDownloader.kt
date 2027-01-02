/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** 单任务下载控制（暂停 / 取消 / 抢断连接）。 */
class DownloadControl {
    @Volatile var paused: Boolean = false
        private set
    @Volatile var canceled: Boolean = false
        private set

    internal val activeCalls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap())

    fun pause() {
        paused = true
        cancelCalls()
    }

    fun cancel() {
        canceled = true
        paused = false
        cancelCalls()
    }

    /** 取消当前所有连接（用于暂停、重连、抢占；controller 仍可复用继续下载）。 */
    fun cancelCalls() {
        activeCalls.toList().forEach { runCatching { it.cancel() } }
        activeCalls.clear()
    }

    internal fun register(call: Call) { activeCalls.add(call) }
    internal fun unregister(call: Call) { activeCalls.remove(call) }
}

/** 服务器探测结果。 */
data class ProbeResult(
    val totalSize: Long,
    val rangeSupported: Boolean,
    val suggestedName: String?,
    val finalUrl: String,
    val mime: String? = null,
)

/** 下载结果。 */
sealed interface DownloadOutcome {
    data class Completed(val file: File, val totalSize: Long, val sha256: String = "") : DownloadOutcome
    object Paused : DownloadOutcome
    object Canceled : DownloadOutcome
    data class Failed(val message: String) : DownloadOutcome
}

/** SHA-256 不匹配。 */
class Sha256MismatchException(val expected: String, val actual: String) :
    java.io.IOException("SHA-256 校验失败：期望 $expected 实际 $actual")

/**
 * 内置 Range 下载引擎：
 * - 分片并发（线程数 1..512，按任务并发由 [DownloadManager] 控制）；
 * - 断点续传（`.yunx-*.part` + `.plan`/`.done`；完成态文件不会被覆盖，暂停不丢已完成分片）；
 * - 分片重试 / 备用 URL / C2 多源分片（按分片轮转镜像源）；
 * - 全局限速（令牌桶）、慢连接抢占（低吞吐连接立即断开换连接续传同一分片）；
 * - 单流 / 多流直写：直写模式直接 seek 写预分配 `.part`，`.plan/.done` 记录分片 SHA-256；
 *   非直写模式写独立分片文件最后顺序合并；
 * - HTTP/2 可关（设置 `http2Enabled`）、读缓冲 16–4096KB、分片级 + 全量 SHA-256。
 */
class ChunkDownloader(
    private val clientProvider: () -> OkHttpClient = { SharedHttpClient.client(DownloadTuning.http2Enabled) },
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {

    // ---------------------------------------------------------------------------------------------
    // 探测
    // ---------------------------------------------------------------------------------------------

    /** 探测大小/Range 支持/建议文件名：先 HEAD，失败或信息不足再 `Range: bytes=0-0` GET。 */
    suspend fun probe(url: String, headers: Map<String, String> = emptyMap()): ProbeResult = withContext(ioDispatcher) {
        val client = clientProvider()
        var size = -1L
        var range = false
        var name: String? = null
        var mime: String? = null
        var finalUrl = url
        // HEAD
        runCatching {
            val req = Request.Builder().url(url).head().applyHeaders(headers).build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    finalUrl = resp.request.url.toString()
                    resp.header("Content-Length")?.toLongOrNull()?.let { if (it > 0) size = it }
                    range = HttpRangePolicy.acceptsRanges(resp)
                    name = HttpRangePolicy.fileNameFromDisposition(resp.header("Content-Disposition"))
                    mime = resp.header("Content-Type")
                }
            }
        }
        // HEAD 已给出明确大小时不再发 Range: bytes=0-0 探测：部分服务端忽略 Range 会返回整文件，
        // 探测阶段读取/丢弃整段响应既浪费流量，也可能让复用连接状态错位；只有大小未知时才 GET 探测。
        if (size <= 0) {
            runCatching {
                val req = Request.Builder().url(url).header("Range", "bytes=0-0")
                    .applyHeaders(headers).get().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 206) {
                        range = true
                        finalUrl = resp.request.url.toString()
                        val cr = HttpRangePolicy.parse(resp.header("Content-Range"))
                        if (cr?.total != null && cr.total > 0) size = cr.total
                        name = name ?: HttpRangePolicy.fileNameFromDisposition(resp.header("Content-Disposition"))
                        mime = mime ?: resp.header("Content-Type")
                    } else if (resp.isSuccessful) {
                        resp.header("Content-Length")?.toLongOrNull()?.let { if (it > 0) size = it }
                        name = name ?: HttpRangePolicy.fileNameFromDisposition(resp.header("Content-Disposition"))
                        mime = mime ?: resp.header("Content-Type")
                        finalUrl = resp.request.url.toString()
                    }
                }
            }
        }
        if (name.isNullOrBlank()) name = HttpRangePolicy.fileNameFromUrl(finalUrl)
        ProbeResult(size, range, name?.takeIf { it.isNotBlank() }, finalUrl, mime)
    }

    // ---------------------------------------------------------------------------------------------
    // 主入口
    // ---------------------------------------------------------------------------------------------

    /**
     * 下载到 [targetFile]（调用方已通过 DownloadPathPolicy 生成不覆盖已有文件的最终路径）。
     * 完成时返回 [DownloadOutcome.Completed] 且目标文件已完整落盘；暂停保留可恢复状态。
     */
    suspend fun download(
        taskId: Long,
        url: String,
        headers: Map<String, String> = emptyMap(),
        mirrors: List<DownloadMirror> = emptyList(),
        targetFile: File,
        config: DownloadRuntimeConfig = DownloadRuntimeConfig(),
        control: DownloadControl = DownloadControl(),
        expectedTotal: Long = -1L,
        expectedSha256: String = "",
        knownRangeSupported: Boolean? = null,
        onProgress: (downloaded: Long, total: Long, doneChunks: Int, totalChunks: Int) -> Unit = { _, _, _, _ -> },
        onEvent: (node: String, detail: String) -> Unit = { _, _ -> },
    ): DownloadOutcome = withContext(ioDispatcher) {
        if (targetFile.exists() && targetFile.length() > 0) {
            return@withContext DownloadOutcome.Completed(targetFile, targetFile.length())
        }
        val sources = buildList {
            add(DownloadMirror(url, headers))
            mirrors.forEach { m ->
                if (m.url.isNotBlank() && none { it.url == m.url }) add(m)
            }
        }
        val probe = runCatching { probe(url, headers) }.getOrElse {
            onEvent("探测", "失败: ${it.message}")
            ProbeResult(expectedTotal, knownRangeSupported ?: false, null, url, null)
        }
        val total = when {
            probe.totalSize > 0 -> probe.totalSize
            expectedTotal > 0 -> expectedTotal
            else -> -1L
        }
        val rangeOk = knownRangeSupported ?: probe.rangeSupported
        onEvent("探测", "大小=$total Range=$rangeOk 源数=${sources.size} 线程=${config.threads.coerceAtLeast(1)}")
        if (total <= 0 || !rangeOk || (config.threads <= 1 && !config.singleThreadDirectWrite)) {
            // 服务器不支持 Range（或大小未知）/ 单线程非直写：回退单连接流式；单线程直写走分片引擎可续传
            if (!rangeOk && total > 0) onEvent("回退", "服务器不支持 Range，回退单连接下载")
            return@withContext downloadSingleStream(taskId, sources, targetFile, total, config, control, expectedSha256, onProgress, onEvent)
        }
        downloadMultiChunk(taskId, sources, targetFile, total, config, control, expectedSha256, onProgress, onEvent)
    }

    // ---------------------------------------------------------------------------------------------
    // 单连接（Range 可续传 / 不支持 Range 重下）
    // ---------------------------------------------------------------------------------------------

    private suspend fun downloadSingleStream(
        taskId: Long,
        sources: List<DownloadMirror>,
        target: File,
        total: Long,
        config: DownloadRuntimeConfig,
        control: DownloadControl,
        expectedSha256: String,
        onProgress: (Long, Long, Int, Int) -> Unit,
        onEvent: (String, String) -> Unit,
    ): DownloadOutcome = withContext(ioDispatcher) {
        val part = DownloadPathPolicy.partFile(target)
        target.parentFile?.mkdirs()
        val limiter = TokenBucket(config.speedLimitBps)
        var attempts = 0
        while (true) {
            if (control.canceled) return@withContext DownloadOutcome.Canceled
            if (control.paused) return@withContext DownloadOutcome.Paused
            val source = sources[attempts % sources.size]
            val existing = if (part.exists()) part.length() else 0L
            if (total > 0 && existing >= total) {
                return@withContext finishPart(part, target, total, expectedSha256, config.fullSha256Enabled || expectedSha256.isNotBlank(), onEvent)
            }
            val req = Request.Builder().url(source.url)
                .applyHeaders(source.headers)
                .apply { if (existing > 0) header("Range", "bytes=$existing-") }
                .get().build()
            val call = clientProvider().newCall(req)
            control.register(call)
            try {
                call.execute().use { resp ->
                    if (resp.code == 416 && total > 0 && part.length() >= total) {
                        return@withContext finishPart(part, target, total, expectedSha256, config.fullSha256Enabled || expectedSha256.isNotBlank(), onEvent)
                    }
                    if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                    val append = existing > 0 && resp.code == 206
                    var written = if (append) existing else 0L
                    var resumedFromZero = existing > 0 && resp.code == 200
                    val out = RandomAccessFile(part, "rw")
                    try {
                        if (!append) { out.setLength(0); out.seek(0) }
                        else out.seek(existing)
                        val body = resp.body ?: throw java.io.IOException("响应体为空")
                        body.byteStream().use { input ->
                            val buf = ByteArray(DownloadTuning.bufferSize.coerceIn(16 * 1024, 4096 * 1024))
                            var lastReport = 0L
                            while (true) {
                                if (control.canceled) return@withContext DownloadOutcome.Canceled
                                if (control.paused) return@withContext DownloadOutcome.Paused
                                val n = input.read(buf)
                                if (n <= 0) break
                                if (resumedFromZero) { out.setLength(0); out.seek(0); written = 0; resumedFromZero = false }
                                out.write(buf, 0, n)
                                written += n
                                limiter.acquire(n)
                                if (written - lastReport >= 256 * 1024 || lastReport == 0L) {
                                    lastReport = written
                                    val reportedTotal = if (total > 0) total else resp.header("Content-Length")?.toLongOrNull() ?: -1L
                                    onProgress(written, reportedTotal, 0, 1)
                                }
                            }
                        }
                    } finally {
                        out.close()
                    }
                    onProgress(written, total, 0, 1)
                    if (total > 0 && written < total) throw java.io.IOException("连接提前结束（$written/$total）")
                    return@withContext finishPart(part, target, total, expectedSha256, config.fullSha256Enabled || expectedSha256.isNotBlank(), onEvent)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (control.canceled) return@withContext DownloadOutcome.Canceled
                if (control.paused) return@withContext DownloadOutcome.Paused
                attempts++
                onEvent("重试", "单连接第 $attempts 次失败: ${e.message}")
                if (attempts > config.maxRetries + 2) {
                    return@withContext DownloadOutcome.Failed(e.message ?: "下载失败")
                }
                delay(HttpRangePolicy.retryDelayMs(attempts - 1))
            } finally {
                control.unregister(call)
            }
        }
        @Suppress("UNREACHABLE_CODE")
        DownloadOutcome.Failed("未知")
    }

    private fun finishPart(
        part: File,
        target: File,
        total: Long,
        expectedSha256: String,
        verifyFull: Boolean,
        onEvent: (String, String) -> Unit,
    ): DownloadOutcome {
        if (verifyFull) {
            val actual = DigestUtil.sha256(part)
            if (expectedSha256.isNotBlank() && !actual.equals(expectedSha256, ignoreCase = true)) {
                part.delete()
                return DownloadOutcome.Failed("SHA-256 校验失败：期望 $expectedSha256 实际 $actual")
            }
            onEvent("校验", "全量 SHA-256=$actual")
        }
        target.parentFile?.mkdirs()
        if (target.exists()) target.delete()
        val moved = runCatching {
            if (part.renameTo(target)) true else {
                part.inputStream().use { input -> target.outputStream().use { out -> input.copyTo(out) } }
                part.delete(); true
            }
        }.getOrDefault(false)
        if (!moved) return DownloadOutcome.Failed("无法写入目标文件 ${target.name}")
        val actual = if (verifyFull) DigestUtil.sha256(target) else ""
        onEvent("完成", "落盘 ${target.name} 大小=${target.length()}")
        return DownloadOutcome.Completed(target, target.length(), actual)
    }

    // ---------------------------------------------------------------------------------------------
    // 多分片并发（直写 / 独立分片合并）
    // ---------------------------------------------------------------------------------------------

    private suspend fun downloadMultiChunk(
        taskId: Long,
        sources: List<DownloadMirror>,
        target: File,
        total: Long,
        config: DownloadRuntimeConfig,
        control: DownloadControl,
        expectedSha256: String,
        onProgress: (Long, Long, Int, Int) -> Unit,
        onEvent: (String, String) -> Unit,
    ): DownloadOutcome = withContext(ioDispatcher) {
        val chunkSize = maxOf(config.chunkSizeBytes, 64 * 1024L).let { cs ->
            // 避免分片数过多（最多约 4096 片），小文件自动放大分片
            val byLimit = (total + 4095) / 4096
            maxOf(cs, byLimit)
        }
        val plan = DirectPartManifest.planFor(total, chunkSize)
        val threads = config.threads.coerceIn(1, DownloadMaxValues.MAX_THREADS).coerceAtMost(plan.chunkCount)
        val directWrite = if (config.threads <= 1) config.singleThreadDirectWrite else config.multiThreadDirectWrite
        target.parentFile?.mkdirs()
        val directPart = DownloadPathPolicy.directPartFile(target)
        val chunkDir = File(target.parentFile, ".${target.name}.chunks").apply { mkdirs() }
        val limiter = TokenBucket(config.speedLimitBps)
        val bytesDownloaded = AtomicLong(0)
        val doneChunks = AtomicInteger(0)
        val totalReported = AtomicLong(0)

        // 1) 建立/恢复分片状态
        val pending = ArrayDeque<Int>()
        val doneByHash = HashMap<Int, String>()
        if (directWrite) {
            val existingPlan = DirectPartManifest.readPlan(directPart)
            val reusable = existingPlan != null && existingPlan.total == plan.total && existingPlan.chunkSize == plan.chunkSize && existingPlan.chunkCount == plan.chunkCount
            if (!reusable) {
                directPart.delete()
                DownloadPathPolicy.directPlanFile(directPart).delete()
                DownloadPathPolicy.directDoneFile(directPart).delete()
                RandomAccessFile(directPart, "rw").use { it.setLength(total) }
                DirectPartManifest.writePlan(directPart, plan)
            } else if (directPart.length() < total) {
                RandomAccessFile(directPart, "rw").use { it.setLength(total) }
            }
            val recorded = DirectPartManifest.readDone(directPart)
            val verified = DirectPartManifest.verifyDone(directPart, plan, recorded)
            // 丢弃坏片记录：改写到只含有效片，后续重下覆盖对应区间
            DirectPartManifest.rewriteDone(directPart, verified.associateWith { recorded.getValue(it) })
            for (i in 0 until plan.chunkCount) {
                if (i in verified) {
                    doneByHash[i] = recorded.getValue(i)
                    doneChunks.incrementAndGet()
                    bytesDownloaded.addAndGet(DirectPartManifest.chunkRange(plan, i).last - DirectPartManifest.chunkRange(plan, i).first + 1)
                } else pending.addLast(i)
            }
            onEvent("恢复", "直写分片 已完成=${doneChunks.get()}/${plan.chunkCount} 待下=${pending.size} 片大小=$chunkSize")
        } else {
            for (i in 0 until plan.chunkCount) {
                val f = File(chunkDir, "chunk_$i.part")
                val range = DirectPartManifest.chunkRange(plan, i)
                val len = range.last - range.first + 1
                if (f.isFile && f.length() == len) {
                    doneChunks.incrementAndGet()
                    bytesDownloaded.addAndGet(len)
                } else {
                    if (f.exists()) f.delete()
                    pending.addLast(i)
                }
            }
            onEvent("恢复", "分片合并模式 已完成=${doneChunks.get()}/${plan.chunkCount} 待下=${pending.size}")
        }
        onProgress(bytesDownloaded.get(), total, doneChunks.get(), plan.chunkCount)

        val queueLock = Any()
        fun takeChunk(): Int? = synchronized(queueLock) { if (pending.isEmpty()) null else pending.removeFirst() }
        fun requeueFront(index: Int) = synchronized(queueLock) { pending.addFirst(index) }

        val slowFloor = DownloadTuning.preemptFloorBps(if (threads > 0) 0 else 0)
        val preemptEnabled = config.slowPreemptEnabled && threads > 1

        val failure = java.util.concurrent.atomic.AtomicReference<String?>(null)

        coroutineScope {
            val workers = List(threads) { workerId ->
                launch {
                    while (true) {
                        if (control.canceled || control.paused || failure.get() != null) break
                        val index = takeChunk() ?: break
                        val range = DirectPartManifest.chunkRange(plan, index)
                        val ok = downloadChunkResilient(
                            taskId = taskId,
                            index = index,
                            start = range.first,
                            end = range.last,
                            total = total,
                            sources = sources,
                            target = target,
                            chunkDir = chunkDir,
                            directPart = if (directWrite) directPart else null,
                            config = config,
                            control = control,
                            limiter = limiter,
                            preemptEnabled = preemptEnabled,
                            slowFloorBps = slowFloor,
                            workerId = workerId,
                            onBytes = { delta ->
                                val downloaded = bytesDownloaded.addAndGet(delta)
                                val now = System.currentTimeMillis()
                                val last = totalReported.get()
                                if (now - last >= 120 || downloaded >= total) {
                                    if (totalReported.compareAndSet(last, now)) {
                                        onProgress(downloaded, total, doneChunks.get(), plan.chunkCount)
                                    }
                                }
                            },
                            onChunkDone = { hash ->
                                doneChunks.incrementAndGet()
                                if (directWrite && hash != null) {
                                    synchronized(doneByHash) { doneByHash[index] = hash }
                                    DirectPartManifest.appendDone(directPart, index, hash)
                                }
                                onProgress(bytesDownloaded.get(), total, doneChunks.get(), plan.chunkCount)
                            },
                            onEvent = onEvent,
                        )
                        when (ok) {
                            ChunkOutcome.OK -> Unit
                            ChunkOutcome.PAUSED, ChunkOutcome.CANCELED -> break
                            ChunkOutcome.RETRY -> { requeueFront(index); delay(200) }
                            ChunkOutcome.FAILED -> {
                                failure.compareAndSet(null, "分片 $index 下载失败")
                                break
                            }
                        }
                    }
                }
            }
            workers.forEach { it.join() }
        }

        if (control.canceled) return@withContext DownloadOutcome.Canceled
        if (control.paused) {
            onEvent("暂停", "已保留 ${doneChunks.get()}/${plan.chunkCount} 个分片，可断点续传")
            return@withContext DownloadOutcome.Paused
        }
        failure.get()?.let { return@withContext DownloadOutcome.Failed(it) }
        if (doneChunks.get() < plan.chunkCount) {
            return@withContext DownloadOutcome.Failed("分片未全部完成（${doneChunks.get()}/${plan.chunkCount}）")
        }

        // 2) 合并 / 完成落盘
        val finalPart: File = if (directWrite) {
            directPart
        } else {
            val merged = DownloadPathPolicy.partFile(target)
            if (merged.exists()) merged.delete()
            merged.outputStream().buffered(1024 * 1024).use { out ->
                for (i in 0 until plan.chunkCount) {
                    val f = File(chunkDir, "chunk_$i.part")
                    f.inputStream().buffered(1024 * 1024).use { it.copyTo(out) }
                }
            }
            chunkDir.deleteRecursively()
            merged
        }
        onEvent("合并", "分片合并完成 ${plan.chunkCount} 片")
        val verify = config.fullSha256Enabled || expectedSha256.isNotBlank()
        val outcome = finishPart(finalPart, target, total, expectedSha256, verify, onEvent)
        if (outcome is DownloadOutcome.Completed && directWrite) {
            DownloadPathPolicy.directPlanFile(directPart).delete()
            DownloadPathPolicy.directDoneFile(directPart).delete()
        }
        outcome
    }

    private enum class ChunkOutcome { OK, RETRY, PAUSED, CANCELED, FAILED }

    private suspend fun downloadChunkResilient(
        taskId: Long,
        index: Int,
        start: Long,
        end: Long,
        total: Long,
        sources: List<DownloadMirror>,
        target: File,
        chunkDir: File,
        directPart: File?,
        config: DownloadRuntimeConfig,
        control: DownloadControl,
        limiter: TokenBucket,
        preemptEnabled: Boolean,
        slowFloorBps: Long,
        workerId: Int,
        onBytes: (Long) -> Unit,
        onChunkDone: (String?) -> Unit,
        onEvent: (String, String) -> Unit,
    ): ChunkOutcome {
        val chunkFile = if (directPart == null) File(chunkDir, "chunk_$index.part") else null
        val expectedLen = end - start + 1
        var attempts = 0
        var preempts = 0
        var attemptBytes = 0L
        val trackBytes: (Long) -> Unit = { d -> attemptBytes += d; onBytes(d) }
        fun rollbackDirectAttempt() {
            if (directPart != null && attemptBytes > 0) {
                onBytes(-attemptBytes)
                attemptBytes = 0L
            }
        }
        while (true) {
            if (control.canceled) return ChunkOutcome.CANCELED
            if (control.paused) return ChunkOutcome.PAUSED
            val already = when {
                directPart != null -> 0L // 直写模式坏片/未完成片整片重下（覆盖区间，简单可靠）
                else -> if (chunkFile!!.isFile) chunkFile.length().coerceAtMost(expectedLen) else 0L
            }
            if (already >= expectedLen && directPart == null) {
                onChunkDone(DigestUtil.sha256(chunkFile!!))
                return ChunkOutcome.OK
            }
            val from = start + already
            val source = sources[(index + attempts) % sources.size]
            val req = Request.Builder().url(source.url)
                .header("Range", "bytes=$from-$end")
                .applyHeaders(source.headers)
                .get().build()
            val call = clientProvider().newCall(req)
            control.register(call)
            var preempted = false
            try {
                call.execute().use { resp ->
                    if (resp.code == 200) {
                        // 服务器忽略 Range 返回整文件：交给单流回退（标记失败让上层回退）
                        if (total > 4 * 1024 * 1024) return ChunkOutcome.FAILED
                        if (already == 0L && expectedLen == total) {
                            // 只有整文件一片时直接顺序写
                            writeChunkBody(resp, if (directPart != null) directPart else chunkFile!!, 0L, expectedLen, control, limiter, preemptEnabled, slowFloorBps, config, trackBytes, index, workerId, onEvent) ?: return ChunkOutcome.RETRY
                            val h = if (directPart != null) DirectPartManifest.hashRange(directPart, start, expectedLen) else DigestUtil.sha256(chunkFile!!)
                            onChunkDone(h); return ChunkOutcome.OK
                        }
                        return ChunkOutcome.FAILED
                    }
                    if (resp.code != 206) throw java.io.IOException("HTTP ${resp.code}")
                    val cr = HttpRangePolicy.parse(resp.header("Content-Range"))
                    if (cr == null || cr.start != from || cr.end != end) {
                        throw java.io.IOException("Content-Range 不匹配: ${resp.header("Content-Range")} 期望 $from-$end")
                    }
                    val targetFile = directPart ?: chunkFile!!
                    val okWrite = writeChunkBody(resp, targetFile, if (directPart != null) from else already, expectedLen - already, control, limiter, preemptEnabled, slowFloorBps, config, trackBytes, index, workerId, onEvent)
                    if (okWrite == null) {
                        // 慢连接抢占：独立分片模式保留已写字节续传；直写模式整片重下并回滚进度计数
                        if (directPart != null) rollbackDirectAttempt()
                        preempts++
                        if (preempts > config.maxRetries + 4) return ChunkOutcome.FAILED
                        onEvent("抢占", "第 $index 片慢连接抢占 #$preempts，换连接")
                        preempted = true
                        return@use
                    }
                    if (directPart == null && chunkFile!!.length() < expectedLen) {
                        throw java.io.IOException("分片写入不足（${chunkFile.length()}/$expectedLen）")
                    }
                    // 直写模式校验整片哈希
                    val hash = if (directPart != null) DirectPartManifest.hashRange(directPart, start, expectedLen) else DigestUtil.sha256(chunkFile!!)
                    if (hash == null) throw java.io.IOException("分片哈希计算失败")
                    onChunkDone(hash)
                    attemptBytes = 0L
                    return ChunkOutcome.OK
                }
                if (preempted) continue
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                rollbackDirectAttempt()
                if (control.canceled) return ChunkOutcome.CANCELED
                if (control.paused) return ChunkOutcome.PAUSED
                attempts++
                if (attempts > config.maxRetries + 2) {
                    onEvent("失败", "片 $index 重试 $attempts 次仍失败: ${e.message}")
                    return ChunkOutcome.FAILED
                }
                onEvent("重连", "片 $index 第 $attempts 次重试: ${e.message}")
                delay(HttpRangePolicy.retryDelayMs(attempts - 1))
            } finally {
                control.unregister(call)
            }
        }
    }

    /**
     * 把响应体写入文件。返回 true=写满预期或流正常结束；null=被慢连接抢占。
     * 直写模式直接 seek 到 [destOffset]（分片起点）覆盖写；独立分片模式在已有长度后追加。
     */
    private suspend fun writeChunkBody(
        resp: okhttp3.Response,
        dest: File,
        destOffset: Long,
        expectedRemaining: Long,
        control: DownloadControl,
        limiter: TokenBucket,
        preemptEnabled: Boolean,
        slowFloorBps: Long,
        config: DownloadRuntimeConfig,
        onBytes: (Long) -> Unit,
        chunkIndex: Int,
        workerId: Int,
        onEvent: (String, String) -> Unit,
    ): Boolean? {
        val body = resp.body ?: return true
        var written = 0L
        val sampleStart = System.currentTimeMillis()
        var sampleBytes = 0L
        val bufSize = DownloadTuning.bufferSize.coerceIn(16 * 1024, 4096 * 1024)
        RandomAccessFile(dest, "rw").use { raf ->
            // 直写模式整片重下：从片起点开始；追加模式（独立分片）destOffset 为已写长度
            var pos = if (destOffset >= 0) destOffset else raf.length()
            raf.seek(pos)
            body.byteStream().use { input ->
                val buf = ByteArray(bufSize)
                while (true) {
                    if (control.canceled || control.paused) break
                    val n = input.read(buf)
                    if (n <= 0) break
                    val allow = minOf(n.toLong(), expectedRemaining - written)
                    if (allow <= 0) break
                    raf.write(buf, 0, allow.toInt())
                    written += allow
                    sampleBytes += allow
                    pos += allow
                    onBytes(allow)
                    limiter.acquire(allow.toInt())
                    if (preemptEnabled && written < expectedRemaining) {
                        val elapsed = System.currentTimeMillis() - sampleStart
                        if (elapsed >= DownloadTuning.preemptMinAgeMs) {
                            val bps = sampleBytes * 1000L / elapsed.coerceAtLeast(1L)
                            if (bps < slowFloorBps) {
                                onEvent("抢占", "worker=$workerId 片=$chunkIndex 速率=${bps}B/s < 阈值=${slowFloorBps}B/s")
                                return null
                            }
                        }
                    }
                }
            }
        }
        return true
    }
}

/** 下载线程/分片等硬上限（集中定义，避免各处写魔法数）。 */
object DownloadMaxValues {
    const val MAX_THREADS = 512
}

/** 全局令牌桶限速（跨任务/分片共享同一速率；0 = 不限速）。 */
class TokenBucket(initialBps: Long) {
    @Volatile var limitBps: Long = initialBps
    private var nextFreeNanos: Long = 0L

    /** 消耗 [bytes] 字节配额：按当前速率计算应等待的时间并挂起。 */
    suspend fun acquire(bytes: Int) {
        if (bytes <= 0) return
        val limit = limitBps
        if (limit <= 0L) return
        val waitNanos: Long = synchronized(this) {
            val now = System.nanoTime()
            val cost = (bytes.toDouble() / limit.toDouble() * 1_000_000_000.0).toLong()
            val start = maxOf(now, nextFreeNanos)
            nextFreeNanos = start + cost
            start - now
        }
        if (waitNanos > 0) {
            val ms = waitNanos / 1_000_000
            if (ms > 0) delay(ms)
        }
    }
}

/** 请求/响应头工具 + 下载专用 OkHttpClient 工厂。 */
object SharedHttpClient {
    private val cache = ConcurrentHashMap<String, OkHttpClient>()

    fun client(http2Enabled: Boolean, proxy: Proxy? = null): OkHttpClient {
        val key = "h2=$http2Enabled;proxy=$proxy"
        return cache.getOrPut(key) {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .connectionPool(ConnectionPool(64, 2, TimeUnit.MINUTES))
                .dispatcher(Dispatcher().apply {
                    maxRequests = 1024
                    maxRequestsPerHost = 512
                })
                .protocols(if (http2Enabled) listOf(Protocol.HTTP_2, Protocol.HTTP_1_1) else listOf(Protocol.HTTP_1_1))
                .apply { if (proxy != null) proxy(proxy) }
                .build()
        }
    }

    fun proxyFrom(settings: DownloadSettings): Proxy? {
        if (settings.proxyMode != DownloadSettings.PROXY_MANUAL) return null
        if (settings.proxyHost.isBlank() || settings.proxyPort !in 1..65535) return null
        return Proxy(Proxy.Type.HTTP, InetSocketAddress(settings.proxyHost, settings.proxyPort))
    }
}

internal fun Request.Builder.applyHeaders(headers: Map<String, String>): Request.Builder {
    headers.forEach { (k, v) ->
        if (k.isNotBlank() && !k.equals("range", ignoreCase = true) && !k.equals("host", ignoreCase = true)) {
            runCatching { header(k, v) }
        }
    }
    return this
}

private fun okhttp3.Response.codeSuffix(): String = ""

private fun MessageDigest.toHex(): String = DigestUtil.hex(digest())
