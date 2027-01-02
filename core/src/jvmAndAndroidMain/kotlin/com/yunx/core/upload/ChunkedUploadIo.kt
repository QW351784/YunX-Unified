// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 upload 包
// 通用上传 IO：区间摘要 / 分块读 / 续传 / 进度 / 取消；平台协议只负责签名与 URL。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/upload/UploadIo.kt (digest / send / ossMultipart / s3Multipart)
// references/yunx_flutter/lib/data/upload/upload_io.dart、upload_http.dart
package com.yunx.core.upload

import java.security.MessageDigest

/** HTTP 发送端口：Android/Windows 各用 OkHttp 4.12.0 注入，core 不绑具体实现。 */
fun interface UploadHttpSender { fun send(request: UploadRequest): UploadResponse }

/**
 * 10 平台共用的 IO 层。只依赖 java.io / java.security，Android 与桌面共用同一份实现，
 * 避免桌面补上传时把签名/分块/续传再写一遍。
 */
class ChunkedUploadIo(
    override val source: UploadSource,
    private val sender: UploadHttpSender,
    private val onProgress: (UploadPhase, Long) -> Unit = { _, _ -> },
    override val token: UploadCancelToken = UploadCancelToken(),
    private val style: UploadSigningStyle = UploadSigningStyle.OSS_V1,
) : UploadIo {
    companion object { const val IO_BUFFER = 64 * 1024 }

    val styleKind: UploadSigningStyle get() = style
    private var lastResponse: UploadResponse? = null
    val lastResponseOrNull: UploadResponse? get() = lastResponse

    init { token.addListener { /* 打断在飞请求由 sender 在平台层处理 */ } }

    override fun progress(phase: UploadPhase, sent: Long) {
        token.throwIfCancelled()
        onProgress(phase, sent.coerceIn(0L, source.size))
    }

    /** 按区间算摘要（各家秒传/分片校验都要），不整文件载入内存。 */
    override fun digestBytes(algorithm: String, start: Long, end: Long): ByteArray {
        UploadPlan.checkRange(source, start, end)
        val digest = MessageDigest.getInstance(algorithm)
        var pos = start
        while (pos < end) {
            token.throwIfCancelled()
            val n = minOf(IO_BUFFER.toLong(), end - pos).toInt()
            digest.update(source.readRange(pos, n))
            pos += n
        }
        return digest.digest()
    }

    fun digestHex(algorithm: String, start: Long = 0L, end: Long = source.size): String =
        UploadSigning.hex(digestBytes(algorithm, start, end))

    /** 迅雷 gcid：每个分块的 SHA1 原始字节再整体 SHA1（见 UploadSigning.gcid）。 */
    fun gcid(plan: UploadChunkPlan): String =
        UploadSigning.gcid(plan.parts.map { digestBytes("SHA-1", it.start, it.end) })

    override fun send(request: UploadRequest): UploadResponse {
        token.throwIfCancelled()
        val response = sender.send(request)
        lastResponse = response
        token.throwIfCancelled()
        return response
    }

    override fun cancel() = token.cancel()

    /**
     * 分块上传 + 续传：跳过 state 已完成分块，逐块回调平台协议构造请求，
     * 返回更新后的检查点（含 ETag），由平台实现最后发 CompleteMultipartUpload。
     */
    fun runChunks(
        plan: UploadChunkPlan,
        initialState: UploadResumeState? = null,
        partRequest: (UploadPart) -> UploadRequest,
    ): UploadResumeState {
        var state = if (UploadPlan.canResume(initialState, source)) initialState!! else
            UploadResumeState(uploadId = "", sourceFingerprint = UploadPlan.fingerprint(source))
        val pending = state.pending(plan)
        progress(UploadPhase.PREPARING, 0)
        for (part in pending) {
            token.throwIfCancelled()
            val request = partRequest(part)
            val response = send(request)
            if (!response.ok) throw UploadException("分片 ${part.number} 上传失败：${response.errorText("HTTP ${response.code}")}")
            val etag = response.header("ETag")?.trim('"') ?: ""
            state = state.withPart(part.copy(etag = etag))
            progress(UploadPhase.UPLOADING, part.end)
        }
        progress(UploadPhase.FINISHING, source.size)
        return state
    }

    /** 合并分片的 XML（OSS/S3 共用），ETag 会做 XML 转义。 */
    fun completeXml(state: UploadResumeState): String =
        UploadSigning.completeXml(state.completed.sortedBy { it.number }.map { "\"${it.etag.orEmpty()}\"" })
}
