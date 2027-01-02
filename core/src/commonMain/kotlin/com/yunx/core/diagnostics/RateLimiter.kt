// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 诊断日志限流
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../util/DiagnosticLog.kt (MAX_LINES_PER_SECOND=300, 有界队列 2000)
package com.yunx.core.diagnostics

import com.yunx.core.storage.Clock

/** 全局每秒最多 300 行；超出的丢弃并累计，每 5 秒记一笔「限流丢弃」告警。 */
class RateLimiter(
    private val clock: Clock,
    private val maxPerSecond: Int = 300,
) {
    private var windowStart = clock.nowMillis()
    private var windowCount = 0
    private var dropped = 0L
    private var lastDropReport = 0L

    fun allow(): Boolean {
        val now = clock.nowMillis()
        if (now - windowStart >= 1000L) {
            windowStart = now
            windowCount = 0
        }
        if (windowCount >= maxPerSecond) {
            dropped++
            return false
        }
        windowCount++
        return true
    }

    /** 距上次报告超过 5 秒且有丢弃时返回累计丢弃量，供写一条 WARN 事件。 */
    fun dropReportIfDue(): Long? {
        val now = clock.nowMillis()
        if (dropped > 0 && now - lastDropReport > 5000L) {
            lastDropReport = now
            return dropped
        }
        return null
    }

    fun dropped(): Long = dropped
    fun windowCount(): Int = windowCount
}
