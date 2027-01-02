// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 upload 包
// UploadIo 分层契约：区间摘要 / HTTP 发送 / 进度 / 取消，10 平台协议只实现 UploadSigning 差异。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/upload/UploadIo.kt
// references/yunx_flutter/lib/data/upload/upload_io.dart、upload_http.dart
package com.yunx.core.upload

/** 统一响应：code / headers / body，平台层只解析自己的 JSON。 */
data class UploadResponse(val code: Int, val headers: Map<String, String> = emptyMap(), val body: String = "") {
    val ok: Boolean get() = code in 200..299
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    fun errorText(fallback: String): String = body.take(200).ifBlank { fallback }
}

data class UploadRequest(
    val url: String,
    val method: String = "PUT",
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val contentType: String? = null,
) {
    /** 诊断用：不输出凭证头的值与 URL 查询串。 */
    fun safeLog(): String = "${method.uppercase()} ${url.substringBefore('?')} headers=[${headers.keys.sorted().joinToString(",")}]"
}

/**
 * 平台上传协议的公共能力端口。
 * 具体平台（Quark/UC/百度/139/123/115/光鸭/蓝奏/优享/迅雷）实现「签名 + 分块 + 合并」，
 * 但都只能通过这个端口读字节、发请求、报进度、检查取消。
 */
interface UploadIo {
    val source: UploadSource
    val token: UploadCancelToken
    fun progress(phase: UploadPhase, sent: Long = 0L)
    fun digestBytes(algorithm: String, start: Long = 0L, end: Long = source.size): ByteArray
    fun send(request: UploadRequest): UploadResponse
    fun cancel()
}

/** 10 个上传协议的签名/参数风格，用于 UploadSigning 分派与能力验收。 */
enum class UploadSigningStyle {
    OSS_V1,       // 夸克 / UC / 光鸭：临时凭据直传
    S3_V4,        // 123 / 115：分片签名
    BAIDU_RAPID,  // 百度：precreate + rapidupload + superfile2
    C139,         // 139：分片 + 服务端合并
    LANZOU_FORM,  // 蓝奏云 / 优享：表单上传
    XUNLEI_GCID,  // 迅雷：gcid + 分块 SHA1
}

/** 平台 → 签名风格，两端一致，避免桌面补上传时漏平台。 */
object UploadSigningStyles {
    fun of(platformKey: String): UploadSigningStyle = when (platformKey.lowercase()) {
        "quark", "uc", "guangya" -> UploadSigningStyle.OSS_V1
        "pan123", "pan115" -> UploadSigningStyle.S3_V4
        "baidu" -> UploadSigningStyle.BAIDU_RAPID
        "c139" -> UploadSigningStyle.C139
        "lanzou", "ilanzou" -> UploadSigningStyle.LANZOU_FORM
        "xunlei" -> UploadSigningStyle.XUNLEI_GCID
        else -> UploadSigningStyle.OSS_V1
    }

    val ALL_PLATFORMS: List<String> = listOf("quark", "uc", "xunlei", "baidu", "c139", "pan123", "pan115", "guangya", "lanzou", "ilanzou")
}
