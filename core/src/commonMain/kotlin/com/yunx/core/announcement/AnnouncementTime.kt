// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 公告时间解析
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/announcement/AnnouncementTime.kt
// references/yunx_flutter/lib/data/announcement/announcement_time.dart
package com.yunx.core.announcement

/** 兼容 `2026-01-01T12:30:00Z` / `+08:00` / `2026-01-01 12:30:00` / 秒级时间戳字符串。 */
object AnnouncementTime {
    fun parse(raw: String?): Long? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        text.toLongOrNull()?.let { return if (it > 100_000_000_000L) it else it * 1000L }
        val normalized = text.replace('T', ' ').replace("Z", " +00:00")
        val datePart = normalized.substringBefore(' ').takeIf { it.length >= 10 } ?: return null
        val y = datePart.substring(0, 4).toIntOrNull() ?: return null
        val mo = datePart.substring(5, 7).toIntOrNull() ?: return null
        val d = datePart.substring(8, 10).toIntOrNull() ?: return null
        val timePart = normalized.substringAfter(' ', "").substringBefore(' ')
        val (h, mi, s) = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""").find(timePart)?.let {
            Triple(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].ifEmpty { "0" }.toInt())
        } ?: Triple(0, 0, 0)
        val offsetMinutes = Regex("""([+-])(\d{2}):(\d{2})""").find(normalized)?.let {
            val sign = if (it.groupValues[1] == "-") -1 else 1
            sign * (it.groupValues[2].toInt() * 60 + it.groupValues[3].toInt())
        } ?: 0
        // 以 UTC 计算，不依赖 java.time / SimpleDateFormat（commonMain 纯 Kotlin）
        val days = daysFromCivil(y, mo, d)
        return (days * 86_400_000L + h * 3_600_000L + mi * 60_000L + s * 1000L) - offsetMinutes * 60_000L
    }

    /** days from 1970-01-01（Howard Hinnant days_from_civil）。 */
    private fun daysFromCivil(y: Int, m: Int, d: Int): Long {
        val yy = (y - if (m <= 2) 1 else 0).toLong()
        val era = kotlin.math.floor((yy / 400).toDouble()).toLong()
        val yoe = yy - era * 400
        val mp = (m + if (m > 2) -3 else 9).toLong()
        val doy = (153 * mp + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }
}
