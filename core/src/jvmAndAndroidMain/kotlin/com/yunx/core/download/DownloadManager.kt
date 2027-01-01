/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import com.yunx.core.api.DownloadRequest
import com.yunx.core.gopeed.GopeedEngine
import com.yunx.core.gopeed.GopeedTaskView
import com.yunx.core.mux.MotionPhotoWriter
import com.yunx.core.p2p.BaiduP2pDownloader
import com.yunx.core.p2p.MagnetLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 平台合轨/抽轨后处理器（由 Windows 端 FFmpeg / mp4parser、Android 端 MediaMuxer 实现后注入）。
 * 返回 true 表示产物 [out] 已写出；失败由调用方标记任务失败（不静默保留无声/坏文件）。
 */
interface DownloadPostProcessor {
    /** DASH 音视频合轨；[video]、[audio] 为已下载的轨道文件。 */
    suspend fun muxDash(video: File, audio: File, out: File): Boolean = false

    /** 抽取视频中的音轨写 `.m4a`。 */
    suspend fun extractAudio(input: File, out: File): Boolean = false

    /** 重新封装为 MP4（Live Photo 的 .mov → .mp4）。 */
    suspend fun remuxToMp4(input: File, out: File): Boolean = false
}

/** 下载队列/引擎调度门面（Android / Windows 共用）。 */
class DownloadManager(
    private val settingsProvider: () -> DownloadSettings,
    private val saveDirProvider: () -> String,
    private val store: DownloadTaskStore = InMemoryDownloadTaskStore(),
    private val chunkDownloader: ChunkDownloader = ChunkDownloader(),
    private val hlsDownloader: HlsDownloader = HlsDownloader(),
    private val gopeed: GopeedEngine? = null,
    private val baiduP2p: BaiduP2pDownloader = BaiduP2pDownloader(),
    var postProcessor: DownloadPostProcessor? = null,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val openFolderHandler: ((File) -> Unit)? = null,
) {
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val _events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 256)
    val events: SharedFlow<DownloadEvent> = _events.asSharedFlow()

    private val controls = ConcurrentHashMap<Long, DownloadControl>()
    private val jobs = ConcurrentHashMap<Long, Job>()

    init {
        val loaded = runCatching { store.loadAll() }.getOrDefault(emptyList())
        _tasks.value = loaded.sortedBy { it.createdAt }
        // 上次进程退出时仍在运行/排队的任务重置为“已暂停”，供用户继续（不自动重跑）
        val recovered = _tasks.value.map { t ->
            if (t.status == DownloadStatus.RUNNING || t.status == DownloadStatus.QUEUED) t.copy(status = DownloadStatus.PAUSED, speed = 0L) else t
        }
        if (recovered != _tasks.value) {
            _tasks.value = recovered
            recovered.forEach { persist(it) }
        }
    }

    private fun settings(): DownloadSettings = settingsProvider().also { DownloadTuning.applyFrom(it) }
    private fun defaultSaveDir(): String = settings().downloadDir.takeIf { it.isNotBlank() } ?: saveDirProvider()

    // ---------------------------------------------------------------------------------------------
    // 入队入口
    // ---------------------------------------------------------------------------------------------

    /** 直链管线入口：消费 [DownloadRequest]（可能因 C1 多账号生成多个任务）。 */
    fun enqueue(request: DownloadRequest, confirmed: Boolean = false): List<DownloadTask> {
        val s = settings()
        val saveDir = request.saveDir?.takeIf { it.isNotBlank() } ?: defaultSaveDir()
        val built = DirectLinkPipeline.buildTasks(request, s, saveDir, confirmed, nowProvider())
        val added = ArrayList<DownloadTask>()
        for (t in built) {
            val task = t.copy(saveDir = t.saveDir.ifBlank { saveDir })
            addTask(task)
            added += task
        }
        schedule()
        return added
    }

    /** 粘贴 http(s) 直链直接下载。 */
    fun enqueuePastedLink(text: String, fileNameOverride: String? = null, saveDir: String? = null): DownloadTask {
        val link = DirectLinkPipeline.fromPastedLink(text, fileNameOverride)
        val req = DownloadRequest(links = listOf(link), platform = link.platform, fileNameOverride = fileNameOverride, saveDir = saveDir)
        return enqueue(req).first()
    }

    /** P2P 输入（磁力 / ed2k / 本地 .torrent 路径）：要求 Gopeed 引擎可用；不做种。 */
    fun enqueueP2p(rawInput: String, saveDir: String? = null): DownloadTask {
        val input = rawInput.trim()
        val kind = MagnetLink.kindOf(input)
        val name = when (kind) {
            "magnet" -> MagnetLink.parse(input)?.displayName ?: "magnet.bin"
            "ed2k" -> MagnetLink.parseEd2k(input)?.fileName ?: "ed2k.bin"
            "torrent" -> File(input).nameWithoutExtension.ifBlank { "torrent.bin" }
            else -> throw IllegalArgumentException("不是磁力 / ed2k / .torrent 输入")
        }
        val task = DownloadTask(
            id = DirectLinkPipeline.nextTaskId(),
            url = input,
            fileName = DownloadPathPolicy.sanitizeName(name),
            saveDir = saveDir?.takeIf { it.isNotBlank() } ?: defaultSaveDir(),
            platform = "p2p",
            sourceKind = kind,
            engine = DownloadEngineKind.GOPEED,
            createdAt = nowProvider(),
            updatedAt = nowProvider(),
            kind = kind,
        )
        addTask(task)
        schedule()
        return task
    }

    /** 百度 P2P/CDN 快照任务（`baidu-p2p://...`）。 */
    fun enqueueBaiduP2p(specUrl: String, fileName: String, headers: Map<String, String>, saveDir: String? = null): DownloadTask {
        val task = DownloadTask(
            id = DirectLinkPipeline.nextTaskId(),
            url = specUrl,
            fileName = DownloadPathPolicy.sanitizeName(fileName),
            saveDir = saveDir?.takeIf { it.isNotBlank() } ?: defaultSaveDir(),
            platform = "baidu",
            sourceKind = "baiduP2p",
            engine = DownloadEngineKind.BAIDU_P2P,
            headers = headers,
            createdAt = nowProvider(),
            updatedAt = nowProvider(),
            kind = "baiduP2p",
        )
        addTask(task)
        schedule()
        return task
    }

    private fun addTask(task: DownloadTask) {
        synchronized(this) {
            _tasks.value = _tasks.value + task
        }
        persist(task)
        DownloadDebugLog.record(task.id, "入队", "kind=${task.kind} 引擎=${task.engine} 大小=${task.totalSize}")
        emit(DownloadEvent.Enqueued(task))
    }

    // ---------------------------------------------------------------------------------------------
    // 调度
    // ---------------------------------------------------------------------------------------------

    @Synchronized
    fun schedule() {
        val s = settings()
        val list = _tasks.value
        val running = jobs.count { !it.value.isCompleted }
        var slots = (s.maxConcurrent - running).coerceAtLeast(0)
        if (slots <= 0) return
        val queued = list.filter { it.status == DownloadStatus.QUEUED }.sortedBy { it.createdAt }
        for (task in queued) {
            if (slots <= 0) break
            if (jobs[task.id]?.isActive == true) continue
            slots--
            val control = DownloadControl()
            controls[task.id] = control
            val job = scope.launch { runTask(task.id) }
            jobs[task.id] = job
        }
    }

    private suspend fun runTask(taskId: Long) {
        var task = get(taskId) ?: return
        val control = controls.getOrPut(taskId) { DownloadControl() }
        val s = settings()
        update(taskId) { c -> c.copy(status = DownloadStatus.RUNNING, speed = 0L, errorMsg = "", updatedAt = nowProvider()) }
        emit(DownloadEvent.Started(task, task.engine))
        DownloadDebugLog.record(taskId, "开始", "engine=${task.engine} threads=${s.threadsFor(task.platform)}")
        try {
            when {
                task.kind == "p2p" || task.engine == DownloadEngineKind.GOPEED && task.kind != "baiduP2p" -> runGopeedTask(taskId, control, s)
                task.engine == DownloadEngineKind.BAIDU_P2P || task.sourceKind == "baiduP2p" || task.url.startsWith("baidu-p2p://") -> runBaiduP2pTask(taskId, control, s)
                task.kind == "hls" -> runHlsTask(taskId, control, s)
                task.kind == "dash" -> runDashTask(taskId, control, s)
                task.kind == "motion" -> runMotionTask(taskId, control, s)
                task.kind == "audio" || task.audioOnly -> runAudioTask(taskId, control, s)
                else -> runHttpTask(taskId, control, s)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            markFailed(taskId, e.message ?: "下载异常")
        } finally {
            jobs.remove(taskId)
            if (get(taskId)?.isActive == true) {
                // 防御：任何未收敛的活动状态落到失败
                markFailed(taskId, "下载器异常退出")
            }
            schedule()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 各类型执行
    // ---------------------------------------------------------------------------------------------

    private fun resolveTarget(task: DownloadTask): File {
        val dir = File(task.saveDir.ifBlank { defaultSaveDir() })
        // 断点续传：已有 savePath 且文件存在视为已完成（不覆盖完成态）
        if (task.savePath.isNotBlank()) {
            val existing = File(task.savePath)
            if (existing.isFile && existing.length() > 0) return existing
        }
        return DownloadPathPolicy.uniqueTarget(dir, task.fileName)
    }

    private fun runtimeConfig(s: DownloadSettings, task: DownloadTask): DownloadRuntimeConfig =
        s.runtimeConfig().copy(threads = s.threadsFor(task.platform))

    private suspend fun runHttpTask(taskId: Long, control: DownloadControl, s: DownloadSettings) {
        val task = get(taskId) ?: return
        val target = resolveTarget(task)
        if (target.isFile && target.length() > 0 && task.savePath == target.absolutePath) {
            markCompleted(taskId, target); return
        }
        val mirrors = buildList {
            task.fallbackUrls.forEach { add(DownloadMirror(it, task.headers)) }
            addAll(task.mirrors)
        }
        val outcome = chunkDownloader.download(
            taskId = taskId,
            url = task.url,
            headers = task.headers,
            mirrors = mirrors,
            targetFile = target,
            config = runtimeConfig(s, task),
            control = control,
            expectedTotal = task.totalSize,
            expectedSha256 = task.sha256,
            onProgress = { downloaded, total, done, totalChunks -> onProgress(taskId, downloaded, total, done, totalChunks) },
            onEvent = { node, detail -> recordDebug(taskId, node, detail) },
        )
        finishWithOutcome(taskId, outcome)
    }

    private suspend fun runHlsTask(taskId: Long, control: DownloadControl, s: DownloadSettings) {
        val task = get(taskId) ?: return
        val target = resolveTarget(task)
        val outcome = hlsDownloader.download(
            url = task.url,
            headers = task.headers,
            target = target,
            control = control,
            onProgress = { bytes, totalSeg, doneSeg ->
                onProgress(taskId, bytes, -1L, doneSeg, totalSeg)
            },
            onEvent = { node, detail -> recordDebug(taskId, node, detail) },
        )
        finishWithOutcome(taskId, outcome)
    }

    private suspend fun runAudioTask(taskId: Long, control: DownloadControl, s: DownloadSettings) {
        val task = get(taskId) ?: return
        val processor = postProcessor
        if (processor == null) {
            // 无抽轨器：退化为普通下载（文件名仍为 m4a 但内容为原文件，明确在错误里说明）
            markFailed(taskId, "当前平台未提供音轨抽取器，无法仅下载音频")
            return
        }
        val dir = File(task.saveDir.ifBlank { defaultSaveDir() }).apply { mkdirs() }
        val temp = DownloadPathPolicy.uniqueTarget(dir, "__yunx_audio_tmp_" + task.id + ".mp4")
        val outcome = chunkDownloader.download(
            taskId = taskId, url = task.url, headers = task.headers,
            mirrors = buildList { task.fallbackUrls.forEach { add(DownloadMirror(it, task.headers)) }; addAll(task.mirrors) },
            targetFile = temp, config = runtimeConfig(s, task), control = control,
            expectedTotal = task.totalSize, expectedSha256 = task.sha256,
            onProgress = { downloaded, total, done, totalChunks -> onProgress(taskId, downloaded, (total.takeIf { it > 0 } ?: task.totalSize), done, totalChunks) },
            onEvent = { node, detail -> recordDebug(taskId, node, detail) },
        )
        when (outcome) {
            is DownloadOutcome.Paused -> markPaused(taskId)
            is DownloadOutcome.Canceled -> markCanceled(taskId)
            is DownloadOutcome.Failed -> markFailed(taskId, outcome.message)
            is DownloadOutcome.Completed -> {
                val outTarget = DownloadPathPolicy.uniqueTarget(dir, DirectLinkPipeline.withExtension(task.fileName, "m4a"))
                val ok = runCatching { processor.extractAudio(temp, outTarget) }.getOrDefault(false)
                temp.delete()
                if (ok && outTarget.isFile && outTarget.length() > 0) markCompleted(taskId, outTarget)
                else { outTarget.delete(); markFailed(taskId, "音轨抽取失败（源文件可能没有音轨）") }
            }
        }
    }

    private suspend fun runDashTask(taskId: Long, control: DownloadControl, s: DownloadSettings) {
        val task = get(taskId) ?: return
        val dir = File(task.saveDir.ifBlank { defaultSaveDir() }).apply { mkdirs() }
        val mode = task.dashMode
        val baseName = task.fileName
        val cfg = runtimeConfig(s, task)
        suspend fun downloadTrack(url: String, headers: Map<String, String>, name: String): File? {
            val target = DownloadPathPolicy.uniqueTarget(dir, name)
            val outcome = chunkDownloader.download(
                taskId = taskId, url = url, headers = headers,
                mirrors = emptyList(), targetFile = target, config = cfg, control = control,
                expectedTotal = -1L, expectedSha256 = "",
                onProgress = { downloaded, total, done, totalChunks -> onProgress(taskId, downloaded, total.takeIf { it > 0 } ?: task.totalSize, done, totalChunks) },
                onEvent = { node, detail -> recordDebug(taskId, "DASH/$node", detail) },
            )
            return when (outcome) {
                is DownloadOutcome.Completed -> outcome.file
                is DownloadOutcome.Paused -> null.also { markPaused(taskId) }
                is DownloadOutcome.Canceled -> null.also { markCanceled(taskId) }
                is DownloadOutcome.Failed -> null.also { markFailed(taskId, outcome.message) }
            }
        }
        when (mode) {
            DashMergeMode.AUDIO_ONLY -> {
                val t = downloadTrack(task.url, task.headers, DirectLinkPipeline.withExtension(baseName, "m4a"))
                if (t != null) markCompleted(taskId, t)
            }
            DashMergeMode.VIDEO_ONLY -> {
                val t = downloadTrack(task.url, task.headers, baseName)
                if (t != null) markCompleted(taskId, t)
            }
            DashMergeMode.SEPARATE -> {
                val v = downloadTrack(task.url, task.headers, baseName)
                if (v == null) return
                val audioUrl = task.dashAudioUrl
                if (audioUrl.isNullOrBlank()) { markCompleted(taskId, v); return }
                val a = downloadTrack(audioUrl, task.dashAudioHeaders, DirectLinkPipeline.withExtension(baseName, "m4s"))
                if (a != null) markCompleted(taskId, v)
            }
            DashMergeMode.MERGE_ONLY -> {
                val processor = postProcessor
                val audioUrl = task.dashAudioUrl
                if (audioUrl.isNullOrBlank()) {
                    val v = downloadTrack(task.url, task.headers, baseName)
                    if (v != null) markCompleted(taskId, v)
                    return
                }
                if (processor == null) { markFailed(taskId, "当前平台未提供 DASH 合轨器"); return }
                val videoTmp = downloadTrack(task.url, task.headers, "video_track_${task.id}.m4s") ?: return
                if (get(taskId)?.status == DownloadStatus.PAUSED || get(taskId)?.status == DownloadStatus.CANCELED) return
                val audioTmp = downloadTrack(audioUrl, task.dashAudioHeaders, "audio_track_${task.id}.m4s") ?: return
                val merged = DownloadPathPolicy.uniqueTarget(dir, DirectLinkPipeline.withExtension(baseName, "mp4"))
                recordDebug(taskId, "合并", "开始 DASH 合轨 ${videoTmp.name} + ${audioTmp.name}")
                val ok = runCatching { processor.muxDash(videoTmp, audioTmp, merged) }.getOrDefault(false)
                if (ok && merged.isFile && merged.length() > 0) {
                    videoTmp.delete(); audioTmp.delete()
                    markCompleted(taskId, merged)
                } else {
                    merged.delete()
                    markFailed(taskId, "DASH 合轨失败（已保留轨道文件）")
                }
            }
        }
    }

    private suspend fun runMotionTask(taskId: Long, control: DownloadControl, s: DownloadSettings) {
        val task = get(taskId) ?: return
        val dir = File(task.saveDir.ifBlank { defaultSaveDir() }).apply { mkdirs() }
        val cfg = runtimeConfig(s, task)
        val stillTmp = DownloadPathPolicy.uniqueTarget(dir, "still_${task.id}.jpg")
        val motionTmp = DownloadPathPolicy.uniqueTarget(dir, "motion_${task.id}.mp4")
        val stillOutcome = chunkDownloader.download(
            taskId, task.url, task.headers, buildList { task.fallbackUrls.forEach { add(DownloadMirror(it, task.headers)) }; addAll(task.mirrors) },
            stillTmp, cfg, control, -1L, "",
            onProgress = { d, t, c, tc -> onProgress(taskId, d, t.takeIf { it > 0 } ?: task.totalSize, c, tc) },
            onEvent = { n, d -> recordDebug(taskId, "静图/$n", d) },
        )
        if (!handleTrackOutcome(taskId, stillOutcome)) { stillTmp.delete(); return }
        val motionUrl = task.motionUrl.orEmpty()
        val motionOutcome = chunkDownloader.download(
            taskId, motionUrl, emptyMap(), emptyList(), motionTmp, cfg.copy(threads = 1), control, -1L, "",
            onProgress = { d, t, c, tc -> onProgress(taskId, d, t.takeIf { it > 0 } ?: task.totalSize, c, tc) },
            onEvent = { n, d -> recordDebug(taskId, "动图/$n", d) },
        )
        if (!handleTrackOutcome(taskId, motionOutcome)) { stillTmp.delete(); motionTmp.delete(); return }
        var mp4 = motionTmp
        if (!motionTmp.name.endsWith(".mp4", true)) {
            val remuxed = DownloadPathPolicy.uniqueTarget(dir, "motion_remux_${task.id}.mp4")
            val ok = postProcessor?.remuxToMp4(motionTmp, remuxed) ?: false
            if (ok) { motionTmp.delete(); mp4 = remuxed } else { stillTmp.delete(); motionTmp.delete(); markFailed(taskId, "Live Photo 视频重封装失败"); return }
        }
        val out = DownloadPathPolicy.uniqueTarget(dir, DirectLinkPipeline.withExtension(task.fileName, "jpg").let { if (it.contains('.')) it else "${task.fileName}.jpg" })
        val ok = MotionPhotoWriter.write(stillTmp, mp4, out)
        stillTmp.delete(); mp4.delete()
        if (ok && out.isFile && out.length() > 0) markCompleted(taskId, out)
        else { out.delete(); markFailed(taskId, "Live Photo 合成失败（静图不是 JPEG 或视频无效）") }
    }

    private fun handleTrackOutcome(taskId: Long, outcome: DownloadOutcome): Boolean = when (outcome) {
        is DownloadOutcome.Completed -> true
        is DownloadOutcome.Paused -> { markPaused(taskId); false }
        is DownloadOutcome.Canceled -> { markCanceled(taskId); false }
        is DownloadOutcome.Failed -> { markFailed(taskId, outcome.message); false }
    }

    private suspend fun runBaiduP2pTask(taskId: Long, control: DownloadControl, s: DownloadSettings) {
        val task = get(taskId) ?: return
        val target = resolveTarget(task)
        val outcome = baiduP2p.download(
            taskId = taskId, specUrl = task.url, headers = task.headers, targetFile = target, settings = s,
            control = control,
            onProgress = { d, t -> onProgress(taskId, d, t, 0, 0) },
            onEvent = { n, d -> recordDebug(taskId, n, d) },
            sha256 = task.sha256,
        )
        finishWithOutcome(taskId, outcome)
    }

    private suspend fun runGopeedTask(taskId: Long, control: DownloadControl, s: DownloadSettings) {
        val task = get(taskId) ?: return
        val engine = gopeed
        if (engine == null) { markFailed(taskId, "当前平台未接入 Gopeed 引擎"); return }
        if (!engine.isInstalled()) { markFailed(taskId, "尚未导入 Gopeed 内核，请在「下载引擎」页下载或本地导入"); return }
        val dir = File(task.saveDir.ifBlank { defaultSaveDir() }).apply { mkdirs() }
        val port = runCatching { engine.ensureStarted(dir, s) }.getOrElse {
            markFailed(taskId, "Gopeed 引擎启动失败：${it.message}"); return
        }
        val engineTaskId = task.engineTaskId.takeIf { it.isNotBlank() } ?: runCatching {
            engine.createTaskFor(enrichP2p(task, s), s, dir.absolutePath)
        }.getOrElse {
            markFailed(taskId, "Gopeed 创建任务失败：${it.message}"); return
        }
        update(taskId) { it.copy(engineTaskId = engineTaskId) }
        recordDebug(taskId, "Gopeed", "任务已创建 engineTaskId=$engineTaskId port=$port")
        var lastDownloaded = -1L
        var lastTime = System.currentTimeMillis()
        while (true) {
            if (control.canceled) {
                runCatching { engine.delete(engineTaskId) }
                markCanceled(taskId); return
            }
            if (control.paused) {
                runCatching { engine.pause(engineTaskId) }
                markPaused(taskId); return
            }
            val view: GopeedTaskView = runCatching { engine.status(engineTaskId) }.getOrElse {
                markFailed(taskId, "Gopeed 状态查询失败：${it.message}"); return
            }
            val now = System.currentTimeMillis()
            val speed = if (lastTime > 0 && view.downloaded >= lastDownloaded) {
                ((view.downloaded - lastDownloaded).coerceAtLeast(0) * 1000L / (now - lastTime).coerceAtLeast(1)).coerceAtLeast(0)
            } else view.speed
            lastDownloaded = view.downloaded; lastTime = now
            val status = engine.mapStatus(view)
            when (status) {
                DownloadStatus.COMPLETED -> {
                    val finalPath = view.savePath.takeIf { it.isNotBlank() }?.let { File(it) }
                        ?: File(dir, view.name.takeIf { it.isNotBlank() } ?: task.fileName)
                    onProgress(taskId, view.total.coerceAtLeast(view.downloaded), view.total, 0, 0, speed)
                    if (finalPath.isFile) markCompleted(taskId, finalPath)
                    else {
                        val candidate = File(dir, task.fileName)
                        if (candidate.isFile) markCompleted(taskId, candidate) else markFailed(taskId, "Gopeed 任务完成但未找到产物")
                    }
                    return
                }
                DownloadStatus.FAILED -> { markFailed(taskId, view.error.ifBlank { "Gopeed 任务失败" }); return }
                DownloadStatus.PAUSED -> { markPaused(taskId); return }
                else -> {
                    onProgress(taskId, view.downloaded, view.total, 0, 0, speed)
                    delay(400)
                }
            }
        }
    }

    /** 磁力补 tracker；.torrent 本地文件转 file/磁力（Gopeed 支持 http/本地? 这里保留原始输入）。 */
    private fun enrichP2p(task: DownloadTask, s: DownloadSettings): DownloadTask {
        if (!MagnetLink.isMagnet(task.url)) return task
        val augmented = com.yunx.core.p2p.TrackerList.augmentMagnet(task.url, s.trackers)
        return if (augmented == task.url) task else task.copy(url = augmented)
    }

    // ---------------------------------------------------------------------------------------------
    // 控制操作
    // ---------------------------------------------------------------------------------------------

    fun pause(taskId: Long) {
        val task = get(taskId) ?: return
        if (!task.isActive) return
        controls[taskId]?.pause()
        jobs[taskId]?.let { job ->
            // 给下载器返回 Paused 的机会；超时由 cancelCalls 已触发
            if (task.engine == DownloadEngineKind.GOPEED) job.cancel()
        }
        if (task.engine == DownloadEngineKind.GOPEED || task.kind == "p2p") {
            markPaused(taskId)
            jobs[taskId]?.cancel()
        }
    }

    fun resume(taskId: Long) {
        val task = get(taskId) ?: return
        if (task.status != DownloadStatus.PAUSED && task.status != DownloadStatus.FAILED) return
        update(taskId) { it.copy(status = DownloadStatus.QUEUED, errorMsg = "", speed = 0L) }
        schedule()
    }

    fun cancel(taskId: Long) {
        val task = get(taskId) ?: return
        if (!task.isActive && task.status != DownloadStatus.PAUSED) return
        controls[taskId]?.cancel()
        if (task.engine == DownloadEngineKind.GOPEED || task.kind == "p2p") {
            jobs[taskId]?.cancel()
            markCanceled(taskId)
        }
    }

    fun retry(taskId: Long) {
        val task = get(taskId) ?: return
        if (task.status != DownloadStatus.FAILED) return
        update(taskId) { it.copy(status = DownloadStatus.QUEUED, errorMsg = "", speed = 0L, retryCount = it.retryCount + 1) }
        schedule()
    }

    fun remove(taskId: Long) {
        controls.remove(taskId)?.cancel()
        jobs.remove(taskId)?.cancel()
        _tasks.value = _tasks.value.filterNot { it.id == taskId }
        runCatching { store.delete(taskId) }
        DownloadDebugLog.drop(taskId)
        emit(DownloadEvent.Removed(taskId))
    }

    fun clearFinished() {
        val removed = _tasks.value.filter { it.isFinished }.map { it.id }
        _tasks.value = _tasks.value.filterNot { it.isFinished }
        runCatching { store.clearFinished() }
        removed.forEach { DownloadDebugLog.drop(it); emit(DownloadEvent.Removed(it)) }
    }

    /** 删除任务及其未完成临时文件（已完成文件默认保留）。 */
    fun removeWithPartials(taskId: Long) {
        val task = get(taskId)
        remove(taskId)
        if (task != null && task.savePath.isBlank()) {
            runCatching {
                val dir = File(task.saveDir)
                val base = dir.toPath()
                if (dir.isDirectory) {
                    dir.listFiles()?.forEach { f ->
                        val n = f.name
                        if (n.contains("${task.id}") || n.startsWith(".${task.fileName}") || n == ".${task.fileName}.chunks") {
                            if (f.isDirectory) f.deleteRecursively() else f.delete()
                        }
                        @Suppress("UNUSED_VARIABLE") val unused = base
                    }
                }
            }
        }
    }

    fun shutdown() {
        controls.values.forEach { it.cancel() }
        jobs.values.forEach { it.cancel() }
        scope.cancel()
    }

    // ---------------------------------------------------------------------------------------------
    // 状态更新
    // ---------------------------------------------------------------------------------------------

    private fun get(taskId: Long): DownloadTask? = _tasks.value.firstOrNull { it.id == taskId }

    @Synchronized
    private fun update(taskId: Long, transform: (DownloadTask) -> DownloadTask): DownloadTask? {
        var updated: DownloadTask? = null
        _tasks.value = _tasks.value.map { t ->
            if (t.id == taskId) transform(t).also { updated = it } else t
        }
        updated?.let { persist(it) }
        return updated
    }

    private fun persist(task: DownloadTask) {
        runCatching { store.save(task) }
    }

    private fun emit(event: DownloadEvent) {
        runCatching { _events.tryEmit(event) }
    }

    private fun recordDebug(taskId: Long, node: String, detail: String = "") {
        DownloadDebugLog.record(taskId, node, detail)
        emit(DownloadEvent.Debug(taskId, node, DownloadDebugLog.redactLine(detail)))
    }

    private fun onProgress(
        taskId: Long, downloaded: Long, total: Long, doneChunks: Int, totalChunks: Int, speed: Long? = null,
    ) {
        val before = get(taskId) ?: return
        val now = nowProvider()
        val computedSpeed = speed ?: run {
            val dt = now - before.updatedAt
            if (dt >= 300 && downloaded >= before.downloadedSize.coerceAtLeast(0)) {
                ((downloaded - before.downloadedSize.coerceAtLeast(0)) * 1000L / dt).coerceAtLeast(0)
            } else before.speed
        }
        val updated = update(taskId) {
            it.copy(
                downloadedSize = downloaded,
                totalSize = if (total > 0) total else it.totalSize,
                doneChunks = doneChunks,
                chunkCount = if (totalChunks > 0) totalChunks else it.chunkCount,
                speed = computedSpeed,
                updatedAt = now,
            )
        } ?: return
        emit(DownloadEvent.Progress(taskId, downloaded, updated.totalSize, computedSpeed))
    }

    private fun finishWithOutcome(taskId: Long, outcome: DownloadOutcome) {
        when (outcome) {
            is DownloadOutcome.Completed -> markCompleted(taskId, outcome.file, outcome.sha256)
            is DownloadOutcome.Paused -> markPaused(taskId)
            is DownloadOutcome.Canceled -> markCanceled(taskId)
            is DownloadOutcome.Failed -> markFailed(taskId, outcome.message)
        }
    }

    private fun markCompleted(taskId: Long, file: File, sha256: String = "") {
        val updated = update(taskId) {
            it.copy(
                status = DownloadStatus.COMPLETED, downloadedSize = file.length(), totalSize = file.length(),
                speed = 0L, savePath = file.absolutePath, errorMsg = "", updatedAt = nowProvider(),
                sha256 = sha256.ifBlank { it.sha256 },
            )
        } ?: return
        recordDebug(taskId, "完成", "文件=${file.name} 路径=${file.absolutePath}")
        emit(DownloadEvent.Completed(updated, file.absolutePath))
        emit(DownloadEvent.StatusChanged(taskId, DownloadStatus.COMPLETED))
        settings().let { s ->
            if (s.openFolderAfterDownload) runCatching { openFolderHandler?.invoke(file.parentFile ?: file) }
        }
    }

    private fun markPaused(taskId: Long) {
        update(taskId) { it.copy(status = DownloadStatus.PAUSED, speed = 0L, updatedAt = nowProvider()) }
        emit(DownloadEvent.StatusChanged(taskId, DownloadStatus.PAUSED, "已暂停（保留断点）"))
        recordDebug(taskId, "暂停", "保留已完成分片")
    }

    private fun markCanceled(taskId: Long) {
        update(taskId) { it.copy(status = DownloadStatus.CANCELED, speed = 0L, updatedAt = nowProvider()) }
        emit(DownloadEvent.StatusChanged(taskId, DownloadStatus.CANCELED, "已取消"))
    }

    private fun markFailed(taskId: Long, message: String) {
        update(taskId) { it.copy(status = DownloadStatus.FAILED, speed = 0L, errorMsg = message.take(500), updatedAt = nowProvider()) }
        recordDebug(taskId, "失败", message)
        emit(DownloadEvent.Failed(taskId, message))
        emit(DownloadEvent.StatusChanged(taskId, DownloadStatus.FAILED, message))
    }

    /** 供 UI 调试页使用：当前所有活动连接/分片计数（近似）。 */
    fun activeSummary(): String {
        val active = _tasks.value.filter { it.isActive }
        return "活动=${active.size} 排队=${_tasks.value.count { it.status == DownloadStatus.QUEUED }} 总=${_tasks.value.size}"
    }
}
