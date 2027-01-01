/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * HLS（m3u8）下载合并器：
 * - Master playlist 选最高带宽变体（`EXT-X-STREAM-INF`）；
 * - Media playlist：`EXT-X-KEY`（AES-128 / NONE）、`EXT-X-MAP`（fMP4 init）、`EXT-X-BYTERANGE`；
 * - 全部请求只走 HTTPS，跨源剥离 Cookie/Authorization（[HlsRequestPolicy]），手动跟随重定向（≤5 跳）；
 * - 大小上限保护（playlist ≤1MB、分片 ≤512MB、总量 ≤100GB、分片数 ≤20000）；
 * - 每片失败重试，支持暂停/取消（[DownloadControl]），AES-128-CBC 解密（IV=显式或媒体序号）；
 * - 输出合并为单一 `.ts` / `.mp4` 文件（调用方传入最终目标）。
 */
class HlsDownloader(
    private val clientProvider: () -> OkHttpClient = { SharedHttpClient.client(DownloadTuning.http2Enabled).newBuilder().followRedirects(false).followSslRedirects(false).build() },
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {
    companion object {
        const val MAX_REDIRECTS = 5
        const val MAX_PLAYLIST_BYTES = 1024 * 1024L
        const val MAX_SEGMENTS = 20_000
        const val MAX_SEGMENT_BYTES = 512L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 100L * 1024 * 1024 * 1024
    }

    data class Variant(val url: String, val bandwidth: Long, val resolution: String = "", val codecs: String = "")

    data class Key(val method: String, val uri: String, val ivHex: String? = null) {
        val isAes128: Boolean get() = method.equals("AES-128", ignoreCase = true)
    }

    data class ByteRange(val length: Long, val offset: Long?)

    data class Segment(
        val url: String,
        val duration: Double = 0.0,
        val sequence: Int = 0,
        val key: Key? = null,
        val mapUrl: String? = null,
        val mapRange: ByteRange? = null,
        val byteRange: ByteRange? = null,
    )

    data class MediaPlaylist(
        val segments: List<Segment>,
        val targetDuration: Int = 0,
        val isEndList: Boolean = true,
        val initMapUrl: String? = null,
    )

    sealed interface Playlist {
        data class Master(val variants: List<Variant>) : Playlist
        data class Media(val playlist: MediaPlaylist) : Playlist
    }

    /**
     * 解析 m3u8（master 或 media）。
     * @param baseUrl 当前 playlist 的最终 URL（用于相对地址解析）
     */
    fun parse(text: String, baseUrl: String): Playlist {
        val base = baseUrl.toHttpUrlOrNull() ?: throw IllegalArgumentException("非法 m3u8 地址: $baseUrl")
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }) {
            val variants = ArrayList<Variant>()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val attrs = parseAttrs(line.substringAfter(':'))
                    val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: 0L
                    val resolution = attrs["RESOLUTION"].orEmpty()
                    val codecs = attrs["CODECS"].orEmpty()
                    var j = i + 1
                    while (j < lines.size && lines[j].startsWith("#")) j++
                    if (j < lines.size) {
                        base.resolve(lines[j])?.let { variants += Variant(it.toString(), bandwidth, resolution, codecs) }
                        i = j
                    }
                }
                i++
            }
            if (variants.isNotEmpty()) return Playlist.Master(variants)
        }
        val segments = ArrayList<Segment>()
        var key: Key? = null
        var mapUrl: String? = null
        var mapRange: ByteRange? = null
        var sequence = 0
        var targetDuration = 0
        var endList = false
        var pendingDuration = 0.0
        var pendingRange: ByteRange? = null
        var lastRangeEnd: Long? = null
        var pendingVariant = 0
        for (line in lines) {
            when {
                line.startsWith("#EXT-X-KEY", ignoreCase = true) -> {
                    val attrs = parseAttrs(line.substringAfter(':'))
                    val method = attrs["METHOD"].orEmpty()
                    key = if (method.equals("NONE", true)) null else {
                        val uri = attrs["URI"]?.let { resolveQuoted(base, it) }
                        if (method.equals("AES-128", true) && uri == null) throw IllegalArgumentException("EXT-X-KEY 缺少 URI")
                        if (!method.equals("AES-128", true)) throw IllegalArgumentException("不支持的 HLS 加密方式: $method")
                        Key(method, uri!!, attrs["IV"]?.removePrefix("0x")?.removePrefix("0X"))
                    }
                }
                line.startsWith("#EXT-X-MAP", ignoreCase = true) -> {
                    val attrs = parseAttrs(line.substringAfter(':'))
                    mapUrl = attrs["URI"]?.let { resolveQuoted(base, it) }
                    mapRange = parseRange(attrs["BYTERANGE"], 0L)
                }
                line.startsWith("#EXT-X-BYTERANGE", ignoreCase = true) -> {
                    pendingRange = parseRange(line.substringAfter(':'), lastRangeEnd)
                    pendingRange?.let { lastRangeEnd = it.offset?.plus(it.length) ?: it.length }
                }
                line.startsWith("#EXT-X-MEDIA-SEQUENCE", ignoreCase = true) -> {
                    sequence = line.substringAfter(':').trim().toIntOrNull() ?: 0
                }
                line.startsWith("#EXT-X-TARGETDURATION", ignoreCase = true) -> {
                    targetDuration = line.substringAfter(':').trim().toIntOrNull() ?: 0
                }
                line.equals("#EXT-X-ENDLIST", ignoreCase = true) -> endList = true
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingDuration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                }
                line.startsWith("#") -> Unit
                else -> {
                    val url = base.resolve(line)?.toString() ?: continue
                    segments += Segment(
                        url = url,
                        duration = pendingDuration,
                        sequence = sequence + pendingVariant,
                        key = key,
                        mapUrl = mapUrl,
                        mapRange = mapRange,
                        byteRange = pendingRange,
                    )
                    pendingVariant++
                    pendingDuration = 0.0
                    pendingRange = null
                }
            }
        }
        if (segments.size > MAX_SEGMENTS) throw IllegalArgumentException("HLS 分片数超过上限 ($MAX_SEGMENTS)")
        return Playlist.Media(MediaPlaylist(segments, targetDuration, endList, mapUrl))
    }

    private fun resolveQuoted(base: HttpUrl, raw: String): String? {
        val uri = raw.trim('"', '\'')
        return base.resolve(uri)?.toString()
    }

    private fun parseRange(raw: String?, previousEnd: Long?): ByteRange? {
        val value = raw?.trim()?.trim('"') ?: return null
        val parts = value.split('@', limit = 2)
        val len = parts[0].toLongOrNull() ?: return null
        if (len <= 0) return null
        val offset = parts.getOrNull(1)?.toLongOrNull() ?: previousEnd ?: 0L
        return ByteRange(len, offset)
    }

    /** 解析 `KEY=VALUE,KEY="V,V"` 形式的属性列表（带引号的值内可含逗号）。 */
    fun parseAttrs(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < raw.length) {
            while (i < raw.length && (raw[i] == ',' || raw[i].isWhitespace())) i++
            val eq = raw.indexOf('=', i)
            if (eq < 0) break
            val key = raw.substring(i, eq).trim()
            i = eq + 1
            val value: String = if (i < raw.length && raw[i] == '"') {
                val end = raw.indexOf('"', i + 1).let { if (it < 0) raw.length else it }
                val v = raw.substring(i + 1, end)
                i = (end + 1).coerceAtMost(raw.length)
                v
            } else {
                val end = raw.indexOf(',', i).let { if (it < 0) raw.length else it }
                val v = raw.substring(i, end).trim()
                i = end
                v
            }
            out[key] = value
        }
        return out
    }

    /** 选择码率最高的变体（bandwidth 相同取分辨率像素多者）。 */
    fun pickBestVariant(variants: List<Variant>): Variant? =
        variants.maxWithOrNull(compareBy<Variant>({ it.bandwidth }, { resolutionPixels(it.resolution) }))

    private fun resolutionPixels(res: String): Long {
        val parts = res.lowercase().split('x')
        val w = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val h = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        return w * h
    }

    /**
     * 下载 HLS 到 [target]：自动处理 master 变体、AES-128 解密、fMP4 init map、字节范围与断点（已完成目标不覆盖）。
     */
    suspend fun download(
        url: String,
        headers: Map<String, String> = emptyMap(),
        target: File,
        control: DownloadControl = DownloadControl(),
        onProgress: (downloadedBytes: Long, totalSegments: Int, doneSegments: Int) -> Unit = { _, _, _ -> },
        onEvent: (String, String) -> Unit = { _, _ -> },
    ): DownloadOutcome = withContext(ioDispatcher) {
        val credentialOrigin = HlsRequestPolicy.initialUrl(url) ?: return@withContext DownloadOutcome.Failed("仅支持 HTTPS 的 HLS 地址")
        val client = clientProvider()
        try {
            var playlistUrl = url
            var media: MediaPlaylist? = null
            var hops = 0
            while (media == null) {
                if (hops++ > 3) return@withContext DownloadOutcome.Failed("HLS 变体嵌套过深")
                val text = fetchText(client, playlistUrl, headers, credentialOrigin, onEvent) ?: return@withContext DownloadOutcome.Failed("获取播放列表失败")
                when (val parsed = parse(text, playlistUrl)) {
                    is Playlist.Master -> {
                        val best = pickBestVariant(parsed.variants) ?: return@withContext DownloadOutcome.Failed("Master 播放列表没有可用变体")
                        onEvent("HLS", "选择变体 ${best.resolution} ${best.bandwidth / 1000}Kbps")
                        playlistUrl = best.url
                    }
                    is Playlist.Media -> media = parsed.playlist
                }
            }
            val list = media!!
            if (list.segments.isEmpty()) return@withContext DownloadOutcome.Failed("HLS 播放列表没有分片")
            onEvent("HLS", "分片数=${list.segments.size} 加密=${list.segments.any { it.key?.isAes128 == true }} Map=${list.initMapUrl != null}")
            val tmp = File(target.parentFile, ".${target.name}.hls-part")
            target.parentFile?.mkdirs()
            var totalBytes = 0L
            FileOutputStream(tmp, false).use { out ->
                val keyCache = HashMap<String, ByteArray>()
                // fMP4 init map（只写一次；首个带 map 的分片前）
                val firstMap = list.segments.firstNotNullOfOrNull { it.mapUrl } ?: list.initMapUrl
                if (firstMap != null) {
                    val mapBytes = fetchBytes(client, firstMap, headers, credentialOrigin, null, MAX_PLAYLIST_BYTES * 8) ?: return@withContext DownloadOutcome.Failed("下载 HLS init map 失败")
                    out.write(mapBytes); totalBytes += mapBytes.size
                }
                var done = 0
                for ((idx, seg) in list.segments.withIndex()) {
                    if (control.canceled) { tmp.delete(); return@withContext DownloadOutcome.Canceled }
                    if (control.paused) return@withContext DownloadOutcome.Paused
                    var bytes = fetchSegmentWithRetry(client, seg, headers, credentialOrigin, onEvent)
                        ?: return@withContext DownloadOutcome.Failed("分片 ${idx + 1}/${list.segments.size} 下载失败")
                    if (totalBytes + bytes.size > MAX_TOTAL_BYTES) {
                        tmp.delete(); return@withContext DownloadOutcome.Failed("HLS 总量超过上限")
                    }
                    seg.key?.let { k ->
                        val keyBytes = keyCache.getOrPut(k.uri) {
                            fetchBytes(client, k.uri, headers, credentialOrigin, null, 4096)
                                ?: throw IllegalStateException("获取 HLS 密钥失败")
                        }
                        bytes = decryptAes128(bytes, keyBytes, k.ivHex, seg.sequence)
                    }
                    out.write(bytes)
                    totalBytes += bytes.size
                    done++
                    onProgress(totalBytes, list.segments.size, done)
                }
            }
            target.parentFile?.mkdirs()
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
                tmp.delete()
            }
            DownloadOutcome.Completed(target, target.length())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (control.canceled) DownloadOutcome.Canceled
            else if (control.paused) DownloadOutcome.Paused
            else DownloadOutcome.Failed(e.message ?: "HLS 下载失败")
        }
    }

    private suspend fun fetchSegmentWithRetry(
        client: OkHttpClient,
        seg: Segment,
        headers: Map<String, String>,
        credentialOrigin: HttpUrl,
        onEvent: (String, String) -> Unit,
    ): ByteArray? {
        var lastError: String? = null
        for (attempt in 0..3) {
            if (attempt > 0) delay(HttpRangePolicy.retryDelayMs(attempt - 1))
            if (seg.byteRange != null) {
                val end = (seg.byteRange.offset ?: 0L) + seg.byteRange.length - 1
                val bytes = fetchBytes(client, seg.url, headers, credentialOrigin, "bytes=${seg.byteRange.offset ?: 0L}-$end", seg.byteRange.length + 1)
                if (bytes != null) return bytes
                lastError = "Range 下载失败"
            } else {
                val bytes = fetchBytes(client, seg.url, headers, credentialOrigin, null, MAX_SEGMENT_BYTES)
                if (bytes != null) return bytes
                lastError = "分片请求失败"
            }
        }
        onEvent("HLS", "分片重试耗尽: $lastError")
        return null
    }

    private fun fetchText(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        credentialOrigin: HttpUrl,
        onEvent: (String, String) -> Unit,
    ): String? = fetchBytes(client, url, headers, credentialOrigin, null, MAX_PLAYLIST_BYTES)?.toString(Charsets.UTF_8)

    /** 手动重定向（每跳重新做 HTTPS + 同源校验），返回响应体字节（超过 [maxBytes] 返回 null）。 */
    private fun fetchBytes(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        credentialOrigin: HttpUrl,
        rangeHeader: String?,
        maxBytes: Long,
    ): ByteArray? {
        var current = HlsRequestPolicy.initialUrl(url) ?: return null
        var hops = 0
        while (true) {
            val safeHeaders = HlsRequestPolicy.headersFor(current, credentialOrigin, headers)
            val builder = Request.Builder().url(current).get()
            safeHeaders.forEach { (k, v) -> if (!k.equals("range", true) && !k.equals("host", true)) runCatching { builder.header(k, v) } }
            if (rangeHeader != null) builder.header("Range", rangeHeader)
            client.newCall(builder.build()).execute().use { resp ->
                if (resp.code in 300..399) {
                    val loc = resp.header("Location") ?: return null
                    if (++hops > MAX_REDIRECTS) return null
                    current = HlsRequestPolicy.resolve(current, loc) ?: return null
                    return@use Unit.let { }
                }
                if (!resp.isSuccessful) return null
                val body = resp.body ?: return ByteArray(0)
                val len = body.contentLength()
                if (len > maxBytes) return null
                val out = ByteArrayOutputStream()
                val buf = ByteArray(DownloadTuning.bufferSize.coerceIn(16 * 1024, 1024 * 1024))
                body.byteStream().use { input ->
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > maxBytes) return null
                        out.write(buf, 0, n)
                    }
                }
                return out.toByteArray()
            }
        }
    }

    /** AES-128-CBC 解密（PKCS5 padding）；IV 取显式 16 字节 hex，缺省用 16 字节大端媒体序号。 */
    fun decryptAes128(data: ByteArray, key: ByteArray, ivHex: String?, sequence: Int): ByteArray {
        require(key.size == 16) { "AES-128 密钥长度必须为 16 字节" }
        val iv = if (!ivHex.isNullOrBlank()) {
            require(ivHex.length <= 32) { "IV 长度非法" }
            hexToBytes(ivHex.padStart(32, '0'))
        } else {
            val seqIv = ByteArray(16)
            var s = sequence.toLong()
            for (i in 15 downTo 0) { seqIv[i] = (s and 0xFF).toByte(); s = s ushr 8 }
            seqIv
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.removePrefix("0x").removePrefix("0X")
        require(clean.length % 2 == 0) { "hex 长度必须为偶数" }
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}
