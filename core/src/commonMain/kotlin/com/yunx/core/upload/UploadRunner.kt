// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 upload 包
// 「选一批文件 → 依次上传」执行器：多选、串行、进度节流、取消、异常收敛成 UploadOutcome。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/upload/UploadRunner.kt (120ms 节流 / cancel / Outcome)
// references/yunx_flutter/lib/data/upload/upload_runner.dart
package com.yunx.core.upload

/**
 * 与平台无关的批量上传编排。各家上传都吃带宽，串行执行；协议实现由 action 注入。
 * 平台层把 UploadIo 适配成自己的协程/线程模型即可，两端复用同一套状态机。
 */
class UploadRunner(
    private val clock: UploadClock = UploadClock { 0L },
    private val onProgress: (UploadProgress?) -> Unit = {},
    private val onFinished: (UploadOutcome) -> Unit = {},
) {
    companion object { const val PROGRESS_INTERVAL_MS = 120L }

    private var lastEmit = -PROGRESS_INTERVAL_MS
    private var cancelRequested = false
    private var activeIo: UploadIo? = null
    private var current: UploadProgress? = null
    private var running = false

    val isRunning: Boolean get() = running

    /** 取消：打断在飞请求，读循环下一轮退出。 */
    fun cancel() {
        if (!isRunning) return
        cancelRequested = true
        current = current?.copy(cancelling = true)
        onProgress(current)
        activeIo?.cancel()
    }

    /**
     * 串行上传一批；单个文件失败即停止后续文件（与 Android/Flutter 现有口径一致）。
     * @param ioFactory 每个文件一份 UploadIo（进度回调由 runner 注入）
     */
    fun run(
        sources: List<UploadSource>,
        ioFactory: (UploadSource, (UploadPhase, Long) -> Unit) -> UploadIo,
        action: (UploadIo, UploadSource) -> UploadResult,
    ): UploadOutcome {
        if (isRunning || sources.isEmpty()) return UploadOutcome(0, 0, false, "没有可上传的文件")
        running = true
        cancelRequested = false
        var uploaded = 0
        var failed = 0
        var cancelled = false
        var error: String? = null
        try {
            loop@ for ((index, source) in sources.withIndex()) {
                if (cancelRequested) { cancelled = true; break }
                val io = ioFactory(source) { phase, sent -> emit(index + 1, sources.size, source, phase, sent) }
                activeIo = io
                try {
                    io.token.throwIfCancelled()
                    val result = action(io, source)
                    if (result.success) uploaded++ else { failed++; error = result.error ?: "上传失败"; break@loop }
                } catch (e: UploadException) {
                    if (e.cancelled || cancelRequested) cancelled = true else { failed++; error = e.message }
                    break@loop
                } catch (e: Exception) {
                    if (cancelRequested || io.token.isCancelled) cancelled = true
                    else { failed++; error = "上传失败：${source.name} ${e.message ?: "网络错误"}" }
                    break@loop
                } finally {
                    activeIo = null
                }
            }
        } finally {
            running = false
            current = null
            onProgress(null)
            activeIo = null
        }
        val outcome = UploadOutcome(uploaded, failed, cancelled, error)
        onFinished(outcome)
        return outcome
    }

    /** 节流上报：阶段变化/传完立刻刷新，其余 120ms 一次。 */
    private fun emit(index: Int, count: Int, source: UploadSource, phase: UploadPhase, sent: Long) {
        val now = clock.nowMs()
        val prev = current
        val phaseChanged = prev == null || prev.phase != phase || prev.index != index
        if (!phaseChanged && now - lastEmit < PROGRESS_INTERVAL_MS && sent < source.size) return
        lastEmit = now
        current = UploadProgress(
            index = index, count = count, name = source.name,
            sent = sent.coerceIn(0L, source.size), size = source.size,
            phase = phase, cancelling = cancelRequested,
        )
        onProgress(current)
    }
}
