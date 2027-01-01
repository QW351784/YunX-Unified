// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 来源：references/YunX-Desktop data/download/HlsDownloader.kt 的播放列表取回/解析部分（04bdd5c）。
// AI-2 接缝：HLS 下载器归 AI-4（core/download），预览侧只需要「取播放列表文本 + 解析」四个函数，
//           这里按原语义独立实现（重定向/凭证头策略与 AI-4 版一致），不跨包依赖。
//           合并后如 AI-4 暴露同形接口，可改绑以消除重复（见 CHANGES.md 风险节）。
package com.yunx.desktop.features.desktop.preview

import com.yunx.desktop.platform.net.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import kotlin.coroutines.coroutineContext

/** HLS 播放列表取回与解析（预览专用；有界、跨域不带凭证、只走 HTTPS）。 */
object PlaylistFetcher {

    private const val MAX_REDIRECTS = 5
    private const val MAX_PLAYLIST_BYTES = 1024 * 1024L
    private const val MAX_SEGMENTS = 20_000

    // 重定向在这里手动处理：跨域跳转不能继承 Cookie/Authorization
    private val client get() = HttpClients.apiClient().newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    data class FetchedText(val finalUrl: HttpUrl, val text: String)

    suspend fun fetchText(
        startUrl: HttpUrl,
        credentialOrigin: HttpUrl,
        headers: Map<String, String>
    ): FetchedText? = withContext(Dispatchers.IO) {
        var current = startUrl
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            val result = executeCancellable(requestFor(current, credentialOrigin, headers)) { response ->
                redirectTarget(response, current)?.let { return@executeCancellable it to null }
                if (!response.isSuccessful) return@executeCancellable null
                val body = response.body ?: return@executeCancellable null
                null to readBoundedText(body.byteStream(), body.contentLength())
            } ?: return@withContext null
            val redirect = result.first
            if (redirect == null) return@withContext FetchedText(current, result.second ?: return@withContext null)
            if (redirectCount >= MAX_REDIRECTS) return@withContext null
            current = redirect
        }
        null
    }

    /** master 播放列表 → 媒体播放列表地址；本身就是媒体列表时原样返回 */
    fun resolveMediaPlaylist(playlistUrl: HttpUrl, text: String): HttpUrl? {
        val lines = text.lineSequence().toList()
        for (index in lines.indices) {
            if (lines[index].startsWith("#EXT-X-STREAM-INF")) {
                val next = lines.getOrNull(index + 1)?.trim() ?: continue
                if (next.isNotBlank() && !next.startsWith("#")) {
                    return HlsRequestPolicy.resolve(playlistUrl, next)
                }
            }
        }
        return playlistUrl
    }

    fun parseSegments(text: String): List<String> = buildList {
        for (line in text.lineSequence()) {
            val value = line.trim()
            if (value.isNotBlank() && !value.startsWith("#")) {
                if (size >= MAX_SEGMENTS) throw IllegalStateException("HLS 分片数量超过限制")
                add(value)
            }
        }
    }

    fun parseMapUri(text: String): String? {
        val line = text.lineSequence().firstOrNull { it.startsWith("#EXT-X-MAP") } ?: return null
        return Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
    }

    private fun requestFor(
        target: HttpUrl,
        credentialOrigin: HttpUrl,
        headers: Map<String, String>
    ): Request = Request.Builder()
        .url(target)
        .apply {
            HlsRequestPolicy.headersFor(target, credentialOrigin, headers)
                .forEach { (name, value) -> header(name, value) }
        }
        .get()
        .build()

    private fun redirectTarget(response: Response, current: HttpUrl): HttpUrl? {
        if (response.code !in 300..399) return null
        val location = response.header("Location") ?: return null
        return HlsRequestPolicy.resolve(current, location)
            ?: throw IllegalArgumentException("HLS 重定向到非 HTTPS 地址")
    }

    private suspend fun <T> executeCancellable(request: Request, block: suspend (Response) -> T): T {
        val call = client.newCall(request)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
        val response = call.execute()
        return try {
            block(response)
        } finally {
            response.close()
            cancelHandle?.dispose()
        }
    }

    private fun readBoundedText(input: java.io.InputStream, declaredLength: Long): String {
        if (declaredLength > MAX_PLAYLIST_BYTES) throw IllegalStateException("HLS 播放列表超过大小限制")
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        input.use {
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                if (output.size().toLong() + count > MAX_PLAYLIST_BYTES) {
                    throw IllegalStateException("HLS 播放列表超过大小限制")
                }
                output.write(buffer, 0, count)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }
}
