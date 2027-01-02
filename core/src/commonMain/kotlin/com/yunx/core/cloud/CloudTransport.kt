// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 10 平台 API 的统一传输端口：平台实现注入，core 不绑 OkHttp / Android / Desktop。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/network/*Api.kt、references/YunX-Desktop/.../data/network/*
package com.yunx.core.cloud

/** 统一请求；body 为 UTF-8 文本或 Base64 编码的二进制，headers 只进网络层。 */
data class CloudHttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val contentType: String? = null,
) {
    /** 诊断/日志用：绝不输出 headers 的值与 URL 查询串。 */
    fun safeLog(): String = "${method.uppercase()} ${url.substringBefore('?')} headers=[${headers.keys.sorted().joinToString(",")}]"
}

data class CloudHttpResponse(val code: Int, val headers: Map<String, String> = emptyMap(), val body: String = "") {
    val ok: Boolean get() = code in 200..299
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    fun json(): Map<String, String> = CloudJson.flat(body)
}

/** 传输端口：suspend 由冻结契约决定，实现可走 OkHttp/HttpURLConnection，平台宿主注入。 */
interface CloudTransport {
    suspend fun execute(request: CloudHttpRequest): CloudHttpResponse
}

/** 只解析一层扁平 key:value（各平台 JSON 结构差异在实现层处理），避免引入 org.json 到 commonMain。 */
object CloudJson {
    fun flat(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val body = text.trim()
        if (!body.startsWith("{") || !body.endsWith("}")) return out
        var i = 1
        while (i < body.length - 1) {
            while (i < body.length - 1 && (body[i].isWhitespace() || body[i] == ',')) i++
            if (body[i] != '"') break
            val keyEnd = body.indexOf('"', i + 1)
            if (keyEnd < 0) break
            val key = body.substring(i + 1, keyEnd)
            var j = keyEnd + 1
            while (j < body.length && body[j] != ':') j++
            if (j >= body.length) break
            j++
            while (j < body.length && body[j].isWhitespace()) j++
            if (j < body.length && body[j] == '"') {
                val end = body.indexOf('"', j + 1)
                if (end < 0) break
                out[key] = body.substring(j + 1, end)
                i = end + 1
            } else {
                var end = j
                while (end < body.length && body[end] != ',' && body[end] != '}') end++
                out[key] = body.substring(j, end).trim()
                i = end
            }
        }
        return out
    }
}
