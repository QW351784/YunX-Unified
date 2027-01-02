// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 upload 包
// 上传 HTTP 发送默认实现（java.net），与 CloudTransport 一样零新增依赖。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/upload/UploadIo.kt (send 请求/响应口径)
package com.yunx.core.upload

import java.net.HttpURLConnection
import java.net.URL

/** 支持取消：发送前检查 token；打断在飞请求由平台层 OkHttp Call.cancel 补齐。 */
class JavaNetUploadSender(
    private val token: UploadCancelToken = UploadCancelToken(),
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000,
) : UploadHttpSender {
    override fun send(request: UploadRequest): UploadResponse {
        token.throwIfCancelled()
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
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val headers = conn.headerFields.entries
                .filter { it.key != null && it.value.isNotEmpty() }
                .associate { it.key!! to it.value.last() }
            return UploadResponse(code, headers, text)
        } finally {
            conn.disconnect()
        }
    }
}
