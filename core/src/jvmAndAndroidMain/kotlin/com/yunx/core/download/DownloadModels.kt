/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

/** DASH 合轨输出模式（桌面端/Android 端下载页共用）。 */
enum class DashMergeMode(val label: String) {
    MERGE_ONLY("合并音视频"),
    AUDIO_ONLY("仅音频"),
    VIDEO_ONLY("仅视频"),
    SEPARATE("分别保存"),
}

/**
 * 下载引擎类型（设置键 `downloadEngine`）。
 */
object DownloadEngineKind {
    const val BUILTIN = "builtin"
    const val GOPEED = "gopeed"
    const val BAIDU_P2P = "baiduP2p"
}

/**
 * 下载任务状态常量（与参考版 `DownloadTaskEntity.STATUS_*` 数值一致，便于迁移旧库）。
 */
object DownloadStatus {
    const val QUEUED = 0
    const val RUNNING = 1
    const val PAUSED = 2
    const val COMPLETED = 3
    const val FAILED = 4
    const val CANCELED = 5

    fun text(status: Int): String = when (status) {
        QUEUED -> "排队中"
        RUNNING -> "下载中"
        PAUSED -> "已暂停"
        COMPLETED -> "已完成"
        FAILED -> "失败"
        CANCELED -> "已取消"
        else -> "未知"
    }
}

/**
 * 统一下载任务模型（Android / Windows 共用）。
 *
 * ★ [headers] 可能含 Referer / Cookie / Authorization，只允许传给下载请求，
 *   **禁止**写日志、导出或展示；[DownloadDebugLog] 会统一脱敏。
 */
data class DownloadTask(
    val id: Long,
    val url: String,
    val fileName: String,
    val saveDir: String,
    val platform: String = "",
    val sourceKind: String = "http",
    val status: Int = DownloadStatus.QUEUED,
    val totalSize: Long = -1L,
    val downloadedSize: Long = -1L,
    val speed: Long = 0L,
    val errorMsg: String = "",
    val headers: Map<String, String> = emptyMap(),
    val fallbackUrls: List<String> = emptyList(),
    /** 额外分片源（C2 单文件多源分片）；空 = 单源。每项为 (url, headers) */
    val mirrors: List<DownloadMirror> = emptyList(),
    val engine: String = DownloadEngineKind.BUILTIN,
    /** Gopeed 引擎任务 id（内置引擎为空） */
    val engineTaskId: String = "",
    /** 保存根目录（任务级）；空 = 使用全局下载目录 */
    val taskSaveDir: String = "",
    /** 最终落盘路径（完成后回填） */
    val savePath: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** 分片数（内置引擎：用于调试页线程/分片表） */
    val chunkCount: Int = 0,
    /** 已完成分片数 */
    val doneChunks: Int = 0,
    /** 任务类型标记：http / hls / dash / motion / audio / p2p / gopeed */
    val kind: String = "http",
    val audioOnly: Boolean = false,
    val dashMode: DashMergeMode = DashMergeMode.MERGE_ONLY,
    val motionUrl: String? = null,
    /** DASH 音频轨（合并模式/AUDIO_ONLY 时使用）；空 = 单轨 */
    val dashAudioUrl: String? = null,
    val dashAudioHeaders: Map<String, String> = emptyMap(),
    val sha256: String = "",
    val retryCount: Int = 0,
) {
    val isActive: Boolean get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING
    val isFinished: Boolean get() = status == DownloadStatus.COMPLETED || status == DownloadStatus.FAILED || status == DownloadStatus.CANCELED
    /** 0..1；未知总大小时返回 -1 */
    val progress: Float
        get() = if (totalSize > 0) (downloadedSize.coerceAtLeast(0).toDouble() / totalSize).coerceIn(0.0, 1.0).toFloat() else -1f
}

/** 多源分片（C2）的一个源。 */
data class DownloadMirror(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

/** 引擎运行参数快照（从设置装配，传给下载引擎）。 */
data class DownloadRuntimeConfig(
    val threads: Int = 32,
    val maxConcurrent: Int = 3,
    val speedLimitBps: Long = 0L,
    val readBufferBytes: Int = 64 * 1024,
    val http2Enabled: Boolean = true,
    val singleThreadDirectWrite: Boolean = false,
    val multiThreadDirectWrite: Boolean = true,
    val slowPreemptEnabled: Boolean = true,
    val slowThresholdBps: Long = 12L * 1024,
    val slowDurationMs: Long = 15_000L,
    val fullSha256Enabled: Boolean = false,
    val maxRetries: Int = 3,
    val chunkSizeBytes: Long = 8L * 1024 * 1024,
    val gopeedMaxRunning: Int = 5,
    val gopeedConnections: Int = 16,
    val proxyHost: String? = null,
    val proxyPort: Int = 0,
)

/** 下载任务事件（供 UI / 调试页订阅；只包含脱敏数据）。 */
sealed interface DownloadEvent {
    data class Enqueued(val task: DownloadTask) : DownloadEvent
    data class Started(val task: DownloadTask, val engine: String) : DownloadEvent
    data class Progress(val taskId: Long, val downloaded: Long, val total: Long, val speed: Long) : DownloadEvent
    data class StatusChanged(val taskId: Long, val status: Int, val message: String = "") : DownloadEvent
    data class Completed(val task: DownloadTask, val savePath: String) : DownloadEvent
    data class Failed(val taskId: Long, val message: String) : DownloadEvent
    data class Debug(val taskId: Long, val node: String, val detail: String = "") : DownloadEvent
    data class Removed(val taskId: Long) : DownloadEvent
}

/** 下载任务持久化端口（由各自平台/存储层实现；默认内存）。 */
interface DownloadTaskStore {
    fun loadAll(): List<DownloadTask>
    fun save(task: DownloadTask)
    fun delete(taskId: Long)
    fun clearFinished()
}

/** 默认内存任务存储（UI 冒烟与单测用）。 */
class InMemoryDownloadTaskStore : DownloadTaskStore {
    private val map = LinkedHashMap<Long, DownloadTask>()
    override fun loadAll(): List<DownloadTask> = synchronized(map) { map.values.toList() }
    override fun save(task: DownloadTask) = synchronized(map) { map[task.id] = task }
    override fun delete(taskId: Long) { synchronized(map) { map.remove(taskId) } }
    override fun clearFinished() { synchronized(map) { map.entries.removeIf { it.value.isFinished } } }
}
