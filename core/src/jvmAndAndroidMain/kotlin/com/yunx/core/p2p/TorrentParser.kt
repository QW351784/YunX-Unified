/*
 * YunX (云析) - Unified shared core, p2p stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.p2p

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * 极简 Bencode 解码 + `.torrent` 元数据解析（纯 Kotlin，不依赖第三方库）：
 * - 解析出 name / infoHash(SHA-1 of raw info dict) / pieceLength / files（路径+大小）/ trackers；
 * - 非法输入抛 [IllegalArgumentException]，不崩溃；
 * - 用于 P2P 分流：本地 `.torrent` 交给 Gopeed 引擎时附 trackers，并展示种子文件清单。
 */
object TorrentParser {

    data class TorrentFile(val path: String, val length: Long)

    data class TorrentMeta(
        val name: String,
        val infoHashHex: String,
        val pieceLength: Long,
        val totalLength: Long,
        val files: List<TorrentFile>,
        val trackers: List<String>,
        val isPrivate: Boolean = false,
    )

    sealed interface BValue {
        data class BInt(val value: Long) : BValue
        data class BBytes(val value: ByteArray) : BValue {
            fun utf8(): String = value.toString(Charsets.UTF_8)
            override fun equals(other: Any?): Boolean = other is BBytes && value.contentEquals(other.value)
            override fun hashCode(): Int = value.contentHashCode()
        }
        data class BList(val items: List<BValue>) : BValue
        data class BDict(val map: Map<String, BValue>) : BValue {
            operator fun get(key: String): BValue? = map[key]
        }
    }

    private class Cursor(val data: ByteArray) {
        var pos = 0
        fun peek(): Int = if (pos < data.size) data[pos].toInt() and 0xFF else -1
    }

    fun decode(data: ByteArray): BValue {
        val c = Cursor(data)
        val value = parseValue(c)
        if (c.pos != data.size) throw IllegalArgumentException("Bencode 尾部有多余数据")
        return value
    }

    private fun parseValue(c: Cursor): BValue {
        return when (val ch = c.peek()) {
            -1 -> throw IllegalArgumentException("Bencode 意外结束")
            'i'.code -> {
                c.pos++
                val end = indexOf(c.data, 'e'.code.toByte(), c.pos)
                if (end < 0) throw IllegalArgumentException("整数缺少结束符")
                val text = String(c.data, c.pos, end - c.pos, Charsets.US_ASCII)
                val v = text.toLongOrNull() ?: throw IllegalArgumentException("非法整数: $text")
                c.pos = end + 1
                BValue.BInt(v)
            }
            'l'.code -> {
                c.pos++
                val items = ArrayList<BValue>()
                while (c.peek() != 'e'.code) {
                    if (c.peek() < 0) throw IllegalArgumentException("列表未闭合")
                    items += parseValue(c)
                }
                c.pos++
                BValue.BList(items)
            }
            'd'.code -> {
                c.pos++
                val map = LinkedHashMap<String, BValue>()
                while (c.peek() != 'e'.code) {
                    if (c.peek() < 0) throw IllegalArgumentException("字典未闭合")
                    val key = parseValue(c) as? BValue.BBytes ?: throw IllegalArgumentException("字典键必须是字符串")
                    map[key.utf8()] = parseValue(c)
                }
                c.pos++
                BValue.BDict(map)
            }
            in '0'.code..'9'.code -> {
                val colon = indexOf(c.data, ':'.code.toByte(), c.pos)
                if (colon < 0) throw IllegalArgumentException("字符串缺少冒号")
                val len = String(c.data, c.pos, colon - c.pos, Charsets.US_ASCII).toIntOrNull()
                    ?: throw IllegalArgumentException("非法字符串长度")
                if (len < 0 || colon + 1 + len > c.data.size) throw IllegalArgumentException("字符串越界")
                val bytes = c.data.copyOfRange(colon + 1, colon + 1 + len)
                c.pos = colon + 1 + len
                BValue.BBytes(bytes)
            }
            else -> throw IllegalArgumentException("未知 Bencode 标记: ${ch.toChar()}")
        }
    }

    private fun indexOf(data: ByteArray, target: Byte, from: Int): Int {
        for (i in from until data.size) if (data[i] == target) return i
        return -1
    }

    /** 在顶层字典里找 `info` 值的原始字节切片（计算 infoHash 必须用原始字节，不能重编码）。 */
    private fun rawInfoSlice(data: ByteArray): ByteArray? {
        if (data.isEmpty() || data[0] != 'd'.code.toByte()) return null
        val c = Cursor(data); c.pos = 1
        while (c.peek() != 'e'.code && c.peek() >= 0) {
            val key = parseValue(c) as? BValue.BBytes ?: return null
            val start = c.pos
            parseValue(c)
            val end = c.pos
            if (key.utf8() == "info") return data.copyOfRange(start, end)
        }
        return null
    }

    fun parse(data: ByteArray): TorrentMeta {
        if (data.size > 64 * 1024 * 1024) throw IllegalArgumentException("种子文件过大")
        val root = decode(data) as? BValue.BDict ?: throw IllegalArgumentException("种子根节点必须是字典")
        val info = root["info"] as? BValue.BDict ?: throw IllegalArgumentException("种子缺少 info 字典")
        val rawInfo = rawInfoSlice(data) ?: throw IllegalArgumentException("无法定位 info 原始字节")
        val infoHash = MessageDigest.getInstance("SHA-1").digest(rawInfo).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val name = (info["name.utf-8"] ?: info["name"])?.let { (it as? BValue.BBytes)?.utf8() }?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("种子缺少名称")
        val pieceLength = (info["piece length"] as? BValue.BInt)?.value ?: 0L
        val isPrivate = (info["private"] as? BValue.BInt)?.value == 1L
        val files = ArrayList<TorrentFile>()
        val singleLength = (info["length"] as? BValue.BInt)?.value
        if (singleLength != null) {
            files += TorrentFile(name, singleLength)
        } else {
            val list = (info["files"] as? BValue.BList)?.items.orEmpty()
            for (item in list) {
                val d = item as? BValue.BDict ?: continue
                val len = (d["length"] as? BValue.BInt)?.value ?: continue
                val pathParts = (d["path.utf-8"] ?: d["path"])?.let { p ->
                    (p as? BValue.BList)?.items?.mapNotNull { (it as? BValue.BBytes)?.utf8() }
                }.orEmpty()
                if (pathParts.isNotEmpty()) files += TorrentFile(pathParts.joinToString("/"), len)
            }
        }
        val trackers = LinkedHashSet<String>()
        (root["announce"] as? BValue.BBytes)?.utf8()?.takeIf { it.isNotBlank() }?.let { trackers += it }
        (root["announce-list"] as? BValue.BList)?.items?.forEach { tier ->
            (tier as? BValue.BList)?.items?.forEach { t ->
                (t as? BValue.BBytes)?.utf8()?.takeIf { it.isNotBlank() }?.let { trackers += it }
            }
        }
        return TorrentMeta(
            name = name,
            infoHashHex = infoHash,
            pieceLength = pieceLength,
            totalLength = files.sumOf { it.length },
            files = files,
            trackers = trackers.toList(),
            isPrivate = isPrivate,
        )
    }

    fun parseFile(file: File): TorrentMeta = parse(file.readBytes())

    // ---------- 编码（测试与构造请求用） ----------

    fun encode(value: Any?): ByteArray {
        val out = ByteArrayOutputStream()
        encodeInto(out, value)
        return out.toByteArray()
    }

    private fun encodeInto(out: ByteArrayOutputStream, value: Any?) {
        when (value) {
            is Int -> out.write("i${value}e".toByteArray())
            is Long -> out.write("i${value}e".toByteArray())
            is String -> encodeInto(out, value.toByteArray(Charsets.UTF_8))
            is ByteArray -> {
                out.write("${value.size}:".toByteArray(Charsets.US_ASCII))
                out.write(value)
            }
            is List<*> -> {
                out.write('l'.code); value.forEach { encodeInto(out, it) }; out.write('e'.code)
            }
            is Map<*, *> -> {
                out.write('d'.code)
                value.entries.map { (it.key as String) to it.value }.sortedBy { it.first }.forEach { (k, v) ->
                    encodeInto(out, k); encodeInto(out, v)
                }
                out.write('e'.code)
            }
            else -> throw IllegalArgumentException("Unsupported bencode type: ${value?.javaClass}")
        }
    }
}
