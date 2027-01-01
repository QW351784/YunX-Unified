/*
 * YunX (云析) - Unified shared core, p2p stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.p2p

import java.net.URLDecoder

/**
 * P2P 输入分流：磁力（`magnet:`）/ ed2k / `.torrent` 本地文件。
 *
 * 磁力解析为纯字符串实现（不用 android.net.Uri）：支持 `xt=urn:btih:<40hex|32base32>`、
 * `dn` 显示名（截断 80 字符）、`tr` Tracker 列表、`xl` 大小；大小写不敏感。
 */
object MagnetLink {
    private const val SCHEME = "magnet:"
    private val BTIH = Regex("(?i)(?:xt=)?urn:btih:([A-Za-z0-9]+)")
    private val BLANK_CHARS = Regex("[\\r\\n\\t]+")
    private const val MAX_NAME_CHARS = 80

    data class MagnetInfo(
        val raw: String,
        val infoHashHex: String,
        val displayName: String,
        val trackers: List<String>,
        val sizeBytes: Long? = null,
        val fileIndex: Int? = null,
    )

    fun isMagnet(url: String): Boolean {
        val text = url.trim()
        return text.length > SCHEME.length && text.regionMatches(0, SCHEME, 0, SCHEME.length, ignoreCase = true)
    }

    fun isEd2k(text: String): Boolean = text.trim().startsWith("ed2k://", ignoreCase = true)

    fun isTorrentFile(path: String): Boolean = path.trim().endsWith(".torrent", ignoreCase = true)

    /** 源类型：magnet / ed2k / torrent / unknown（供下载管线分流与 UI 图标）。 */
    fun kindOf(input: String): String = when {
        isMagnet(input) -> "magnet"
        isEd2k(input) -> "ed2k"
        isTorrentFile(input) -> "torrent"
        else -> "unknown"
    }

    /** 解析磁力链接；无有效 btih 返回 null。 */
    fun parse(url: String): MagnetInfo? {
        if (!isMagnet(url)) return null
        val text = url.trim()
        val query = text.substringAfter('?', "")
        val params = query.split('&').filter { it.isNotEmpty() }
        var infoHash: String? = null
        val trackers = ArrayList<String>()
        var name = ""
        var size: Long? = null
        var index: Int? = null
        for (p in params) {
            val eq = p.indexOf('=')
            val key = (if (eq >= 0) p.substring(0, eq) else p).lowercase()
            val value = if (eq >= 0) p.substring(eq + 1) else ""
            val decoded = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            when (key) {
                "xt" -> if (infoHash == null) {
                    val m = BTIH.find(decoded) ?: BTIH.find(value)
                    if (m != null) infoHash = normalizeInfoHash(m.groupValues[1])
                }
                "dn" -> name = BLANK_CHARS.replace(decoded, " ").trim().take(MAX_NAME_CHARS)
                "tr" -> decoded.trim().takeIf { it.isNotEmpty() }?.let { trackers += it }
                "xl" -> size = decoded.trim().toLongOrNull()?.takeIf { it > 0 }
                "so" -> index = decoded.trim().toIntOrNull()?.takeIf { it >= 0 }?.let { it - 1 }
            }
        }
        val hash = infoHash ?: return null
        if (name.isBlank()) name = "${hash.take(8)}.magnet"
        return MagnetInfo(text, hash, name, trackers.distinct(), size, index)
    }

    /** 40 位 hex 统一小写；32 位 base32 解码成 20 字节转 hex。 */
    fun normalizeInfoHash(raw: String): String? {
        val value = raw.trim()
        if (value.length == 40 && value.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return value.lowercase()
        if (value.length == 32) {
            val bytes = base32Decode(value) ?: return null
            return bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }
        return null
    }

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun base32Decode(input: String): ByteArray? {
        val text = input.trimEnd('=').uppercase()
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in text) {
            val v = BASE32_ALPHABET.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    /** ed2k 链接：`ed2k://|file|name|size|hash32|/`。返回 (name, size, hash) 或 null。 */
    data class Ed2kInfo(val raw: String, val fileName: String, val sizeBytes: Long, val hash: String)

    fun parseEd2k(text: String): Ed2kInfo? {
        val t = text.trim()
        if (!isEd2k(t)) return null
        val parts = t.trim('/').split('|')
        if (parts.size < 5 || !parts[1].equals("file", true)) return null
        val name = runCatching { URLDecoder.decode(parts[2], "UTF-8") }.getOrDefault(parts[2])
        val size = parts[3].toLongOrNull() ?: return null
        val hash = parts[4].lowercase()
        if (hash.length != 32 || !hash.all { it.isDigit() || it in 'a'..'f' }) return null
        return Ed2kInfo(t, name, size, hash)
    }
}
