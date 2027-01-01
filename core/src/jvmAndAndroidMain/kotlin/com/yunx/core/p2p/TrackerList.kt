/*
 * YunX (云析) - Unified shared core, p2p stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.p2p

import com.yunx.core.download.DownloadSettings
import java.net.URI

/**
 * Tracker 列表管理与 peer 概览（桌面 Tracker 页 / Android Tracker 页共用）：
 * - 校验 protocol 只允许 udp/http/https；
 * - 去重、去空白、限制单条长度与总数（最多 200 条）；
 * - DHT 开关由设置键 `p2pDhtEnabled` 控制；
 * - 磁力链接补全 tracker（Gopeed 任务 extra.trackers 使用）。
 */
object TrackerList {
    const val MAX_TRACKERS = 200
    private val ALLOWED_SCHEMES = setOf("udp", "http", "https")
    private val TRACKER_LINE = Regex("""^(udp|https?)://[^\s/:]+(?::\d{1,5})?(/\S*)?$""", RegexOption.IGNORE_CASE)

    fun defaults(): List<String> = DownloadSettings.DEFAULT_TRACKERS

    fun isValid(url: String): Boolean {
        val text = url.trim()
        if (text.isEmpty() || text.length > 512) return false
        if (!TRACKER_LINE.matches(text)) return false
        val scheme = runCatching { URI(text).scheme }.getOrNull()?.lowercase() ?: return false
        if (scheme !in ALLOWED_SCHEMES) return false
        val port = runCatching { URI(text).port }.getOrNull()
        return port == null || port <= 0 || port in 1..65535
    }

    /** 规范化整表：去掉空白/非法/重复项，保持顺序，最多 200 条。 */
    fun normalize(list: List<String>): List<String> = list.asSequence()
        .map { it.trim() }
        .filter { isValid(it) }
        .distinct()
        .take(MAX_TRACKERS)
        .toList()

    /** 添加一条：非法返回原列表 + false；重复也返回 false（不重复添加）。 */
    fun add(current: List<String>, newTracker: String): Pair<List<String>, Boolean> {
        val t = newTracker.trim()
        if (!isValid(t)) return current to false
        if (current.any { it.equals(t, ignoreCase = true) }) return current to false
        if (current.size >= MAX_TRACKERS) return current to false
        return (current + t) to true
    }

    fun remove(current: List<String>, tracker: String): List<String> =
        current.filterNot { it.equals(tracker.trim(), ignoreCase = true) }

    /** 重置为默认公共 Tracker 列表。 */
    fun reset(): List<String> = defaults()

    /** 给磁力链接补上 tracker（已存在的跳过；返回可直接交给 Gopeed 的链接）。 */
    fun augmentMagnet(magnet: String, trackers: List<String>): String {
        val info = MagnetLink.parse(magnet) ?: return magnet
        val existing = info.trackers.map { it.lowercase() }.toSet()
        val extra = normalize(trackers).filter { it.lowercase() !in existing }
        if (extra.isEmpty()) return magnet
        val sep = if (magnet.contains('?')) "&" else "?"
        return magnet + extra.joinToString("") { "&tr=${encodeComponent(it)}" }.let { if (sep == "?") "?" + it.removePrefix("&") else it }
    }

    private fun encodeComponent(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** 取 torrent 的 info 字典的 base64（Gopeed 磁力/种子任务可选参数，用于本地 .torrent 转磁力）。 */
    fun magnetFromTorrent(meta: TorrentParser.TorrentMeta, rawTorrent: ByteArray, trackers: List<String>): String? {
        val slice = extractInfoSlice(rawTorrent) ?: return null
        val b64 = java.util.Base64.getEncoder().encodeToString(slice)
        val trs = normalize(trackers + meta.trackers)
        return buildString {
            append("magnet:?xt=urn:btih:").append(meta.infoHashHex)
            append("&dn=").append(encodeComponent(meta.name))
            trs.forEach { append("&tr=").append(encodeComponent(it)) }
            append("&xs=").append(encodeComponent("urn:btih:" + b64))
        }
    }

    private fun extractInfoSlice(data: ByteArray): ByteArray? {
        // 与 TorrentParser.rawInfoSlice 同样的定位逻辑；放在这里避免暴露内部游标
        val root = runCatching { TorrentParser.decode(data) }.getOrNull() ?: return null
        if (root !is TorrentParser.BValue.BDict) return null
        val c = CursorForSlice(data); c.pos = 1
        while (c.pos < data.size && data[c.pos] != 'e'.code.toByte()) {
            val key = runCatching { parseKey(data, c) }.getOrNull() ?: return null
            val start = c.pos
            if (!skipValue(data, c)) return null
            val end = c.pos
            if (key == "info") return data.copyOfRange(start, end)
        }
        return null
    }

    private class CursorForSlice(val data: ByteArray) { var pos = 0 }

    private fun parseKey(data: ByteArray, c: CursorForSlice): String {
        val colon = (c.pos until data.size).first { data[it] == ':'.code.toByte() }
        val len = String(data, c.pos, colon - c.pos, Charsets.US_ASCII).toInt()
        val key = String(data, colon + 1, len, Charsets.UTF_8)
        c.pos = colon + 1 + len
        return key
    }

    private fun skipValue(data: ByteArray, c: CursorForSlice): Boolean {
        if (c.pos >= data.size) return false
        when (val ch = data[c.pos].toInt().toChar()) {
            'i' -> {
                val end = (c.pos until data.size).firstOrNull { data[it] == 'e'.code.toByte() } ?: return false
                c.pos = end + 1; return true
            }
            'l', 'd' -> {
                val dict = ch == 'd'
                c.pos++
                while (c.pos < data.size && data[c.pos] != 'e'.code.toByte()) {
                    if (dict) { if (!skipValue(data, c)) return false }
                    if (!skipValue(data, c)) return false
                }
                if (c.pos >= data.size) return false
                c.pos++; return true
            }
            in '0'..'9' -> {
                val colon = (c.pos until data.size).firstOrNull { data[it] == ':'.code.toByte() } ?: return false
                val len = String(data, c.pos, colon - c.pos, Charsets.US_ASCII).toIntOrNull() ?: return false
                c.pos = colon + 1 + len
                return c.pos <= data.size
            }
            else -> return false
        }
    }
}

/** 一个 peer 的连接概览（调试/引擎页 peer 概览表）。 */
data class PeerInfo(
    val address: String,
    val client: String = "",
    val direction: String = "", // incoming / outgoing
    val progress: Float = 0f,
    val downloadSpeed: Long = 0L,
    val uploadSpeed: Long = 0L,
    val flags: String = "",
)

/** peer 概览汇总（仅供展示，不做种：上传速度仅统计引擎上报值）。 */
data class PeerOverview(
    val peers: List<PeerInfo> = emptyList(),
    val connected: Int = 0,
    val dhtEnabled: Boolean = true,
) {
    val totalDownSpeed: Long get() = peers.sumOf { it.downloadSpeed }
    val totalUpSpeed: Long get() = peers.sumOf { it.uploadSpeed }
}
