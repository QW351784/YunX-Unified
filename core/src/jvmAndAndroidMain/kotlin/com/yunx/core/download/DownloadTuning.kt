/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

/**
 * 下载引擎调优参数（进程内单例，@Volatile 注入）。
 *
 * 设置变更时调用 [applyFrom] 重新装配；对新任务/新分片请求及看门狗下一周期生效。
 * 默认值：读缓冲 64KB、抢占开启、阈值 12KB/s、判定 15s。
 */
object DownloadTuning {
    @Volatile var bufferSize: Int = 64 * 1024
    @Volatile var preemptEnabled: Boolean = true
    @Volatile var preemptMinBps: Long = 12L * 1024
    @Volatile var preemptMinAgeMs: Long = 15_000L
    @Volatile var http2Enabled: Boolean = true
    @Volatile var speedLimitBps: Long = 0L
    @Volatile var singleThreadDirectWrite: Boolean = false
    @Volatile var multiThreadDirectWrite: Boolean = true
    @Volatile var fullSha256Enabled: Boolean = false
    @Volatile var downloadDebugEnabled: Boolean = false

    fun applyFrom(settings: DownloadSettings) {
        val cfg = settings.runtimeConfig()
        bufferSize = cfg.readBufferBytes
        preemptEnabled = cfg.slowPreemptEnabled
        preemptMinBps = cfg.slowThresholdBps
        preemptMinAgeMs = cfg.slowDurationMs
        http2Enabled = cfg.http2Enabled
        speedLimitBps = cfg.speedLimitBps
        singleThreadDirectWrite = cfg.singleThreadDirectWrite
        multiThreadDirectWrite = cfg.multiThreadDirectWrite
        fullSha256Enabled = cfg.fullSha256Enabled
        downloadDebugEnabled = settings.downloadDebugEnabled
        DownloadDebugLog.setEnabled(settings.downloadDebugEnabled)
    }

    /** 慢连接判定阈值 = max(用户设定绝对值, 本任务平均单连接速度 / 2)。 */
    @JvmStatic
    fun preemptFloorBps(avgPerConnBps: Long): Long = maxOf(preemptMinBps, avgPerConnBps / 2)

    /** 按平台解析线程数：先查平台专属表，再回退通用线程数，钳制到 1..512。 */
    @JvmStatic
    fun threadsFor(platform: String, settings: DownloadSettings): Int = settings.threadsFor(platform)
}
