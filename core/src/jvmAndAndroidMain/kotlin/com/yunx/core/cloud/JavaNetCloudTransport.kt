// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// Android/桌面共用传输实现：java.net.HttpURLConnection 零新依赖，OkHttp 4.12.0 由宿主按需替换。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: docs/YunX-Unified分工说明.md §2 (OkHttp 4.12.0 / org.json 版本锁死，不自行加依赖)
// references/YunX/.../data/network/*Api.kt (请求头口径)
package com.yunx.core.cloud

import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/** 默认 CloudTransport；宿主可注入 OkHttp 版本，接口不变。 */
class JavaNetCloudTransport(private val connectTimeoutMs: Int = 15_000, private val readTimeoutMs: Int = 30_000) : CloudTransport {
    override suspend fun execute(request: CloudHttpRequest): CloudHttpResponse {
        val conn = URL(request.url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.requestMethod = request.method.uppercase()
            request.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            request.contentType?.let { conn.setRequestProperty("Content-Type", it) }
            request.body?.let { body ->
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { out: OutputStream -> out.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val headers = conn.headerFields.entries
                .filter { it.key != null && it.value.isNotEmpty() }
                .associate { it.key!!.lowercase() to it.value.last() }
            return CloudHttpResponse(code, headers, text)
        } finally {
            conn.disconnect()
        }
    }
}
