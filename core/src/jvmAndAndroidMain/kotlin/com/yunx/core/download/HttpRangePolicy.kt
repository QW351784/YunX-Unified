/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import okhttp3.Response

/** HTTP Range / Content-Range / Content-Disposition 解析策略（纯函数，可单测）。 */
object HttpRangePolicy {

    data class ContentRange(val start: Long, val end: Long, val total: Long?)

    private val RANGE_RE = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
    private val UNSATISFIED_RE = Regex("""bytes\s+\*/(\d+)""", RegexOption.IGNORE_CASE)

    fun parse(value: String?): ContentRange? {
        val match = RANGE_RE.matchEntire(value?.trim().orEmpty()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].takeUnless { it == "*" }?.toLongOrNull()
        if (start < 0 || end < start || (total != null && end >= total)) return null
        return ContentRange(start, end, total)
    }

    /** 416 响应的总长度（`Content-Range: bytes * /N`）。 */
    fun parseUnsatisfiedTotal(value: String?): Long? =
        UNSATISFIED_RE.matchEntire(value?.trim().orEmpty())?.groupValues?.get(1)?.toLongOrNull()

    fun matches(value: String?, requestedStart: Long, requestedEnd: Long?): Boolean {
        val range = parse(value) ?: return false
        if (range.start != requestedStart) return false
        return requestedEnd == null || range.end == requestedEnd
    }

    /** 服务器是否声明支持 Range（`Accept-Ranges: bytes`）。 */
    fun acceptsRanges(response: Response): Boolean =
        response.header("Accept-Ranges").orEmpty().contains("bytes", ignoreCase = true) ||
            response.code == 206

    /**
     * 从 Content-Disposition 提取文件名：支持 `filename="a b.mp4"` 与 RFC 5987 `filename*=UTF-8''%E4%B8%AD.mp4`。
     * 无法解析返回 null。
     */
    fun fileNameFromDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val star = Regex("""filename\*\s*=\s*([^;]+)""", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)?.trim()
        if (!star.isNullOrBlank()) {
            val value = star.trim('"', '\'')
            val parts = value.split("''", limit = 2)
            val encoded = if (parts.size == 2) parts[1] else parts[0]
            val charset = if (parts.size == 2) parts[0].substringAfterLast("'").ifBlank { "UTF-8" } else "UTF-8"
            return runCatching { java.net.URLDecoder.decode(encoded, charset) }.getOrNull()?.takeIf { it.isNotBlank() }
        }
        val plain = Regex("""filename\s*=\s*"((?:[^"\\]|\\.)*)"""", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)
            ?: Regex("""filename\s*=\s*([^;\s]+)""", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)?.trim('"')
        return plain?.replace("\\\"", "\"")?.takeIf { it.isNotBlank() }
    }

    /** 从 URL 提取最后一段路径作为文件名（去掉查询串）。 */
    fun fileNameFromUrl(url: String): String? {
        val path = url.substringBefore('#').substringBefore('?').trimEnd('/')
        val last = path.substringAfterLast('/')
        if (last.isBlank()) return null
        return runCatching { java.net.URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
    }

    /** 失败重试退避（毫秒）：线性递增，最多 3 秒。 */
    fun retryDelayMs(attempt: Int): Long = (500L * (attempt + 1)).coerceAtMost(3000L)
}

/** SHA-256 / 十六进制工具。 */
object DigestUtil {
    private val HEX = "0123456789abcdef".toCharArray()

    fun hex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX[v ushr 4]
            out[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(out)
    }

    fun sha256(bytes: ByteArray): String =
        hex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))

    fun sha256(file: java.io.File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1024 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }
}
