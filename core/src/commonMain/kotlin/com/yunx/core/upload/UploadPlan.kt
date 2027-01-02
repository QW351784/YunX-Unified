// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 upload 包
// 分块规划 / 续传状态：把 10 平台的「签名 → 分块 → 合并」差异收敛成可单测的纯计算。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/upload/UploadIo.kt (MIN_PART_SIZE / ossMultipart / s3Multipart)
// references/yunx_flutter/lib/data/upload/upload_io.dart、upload_runner.dart
package com.yunx.core.upload

/** 一个分块：[start, end)，序号从 1 起，ETag 由服务端合并阶段返回。 */
data class UploadPart(val number: Int, val start: Long, val end: Long, val etag: String? = null) {
    val length: Long get() = end - start
}

data class UploadChunkPlan(
    val parts: List<UploadPart>,
    val partSize: Long,
    val multipart: Boolean,
) {
    val totalBytes: Long get() = parts.sumOf { it.length }
}

/** 续传检查点：uploadId + 已完成分块 ETag，平台实现可序列化到自己的私有存储。 */
data class UploadResumeState(
    val uploadId: String,
    val completed: List<UploadPart> = emptyList(),
    val sourceFingerprint: String,
) {
    fun pending(plan: UploadChunkPlan): List<UploadPart> {
        val done = completed.map { it.number }.toSet()
        return plan.parts.filterNot { it.number in done }
    }

    fun isComplete(plan: UploadChunkPlan): Boolean = pending(plan).isEmpty()

    fun withPart(part: UploadPart): UploadResumeState =
        copy(completed = (completed.filterNot { it.number == part.number } + part).sortedBy { it.number })
}

object UploadPlan {
    const val MIN_PART_SIZE = 8L * 1024 * 1024
    const val DEFAULT_PART_SIZE = 8L * 1024 * 1024
    const val OSS_MAX_PARTS = 10_000

    /** 分块规划：小文件走单请求；大文件按 partSize 切，最后一块可短。 */
    fun chunk(size: Long, partSize: Long = DEFAULT_PART_SIZE): UploadChunkPlan {
        require(size >= 0) { "文件大小不能为负" }
        require(partSize > 0) { "分块大小必须为正" }
        if (size == 0L) return UploadChunkPlan(listOf(UploadPart(1, 0, 0)), partSize, false)
        if (size <= partSize) return UploadChunkPlan(listOf(UploadPart(1, 0, size)), partSize, false)
        val effective = partSize.coerceAtLeast(MIN_PART_SIZE)
        require(size / effective + 1 <= OSS_MAX_PARTS) { "分块数超过 OSS/S3 上限 $OSS_MAX_PARTS" }
        val parts = mutableListOf<UploadPart>()
        var start = 0L
        var number = 1
        while (start < size) {
            val end = minOf(start + effective, size)
            parts.add(UploadPart(number++, start, end))
            start = end
        }
        return UploadChunkPlan(parts, effective, true)
    }

    /** 分块数超限前给出需要的最小 partSize，便于平台实现自动调档。 */
    fun minimumPartSize(size: Long): Long {
        var p = DEFAULT_PART_SIZE
        while (p < Long.MAX_VALUE / 2 && (size + p - 1) / p > OSS_MAX_PARTS) p *= 2
        return p
    }

    /** 区间校验：用于 UploadIo 的 digest / send 前置检查。 */
    fun checkRange(source: UploadSource, start: Long, end: Long) {
        require(start >= 0 && end >= start && end <= source.size) { "上传区间越界" }
    }

    /** 秒传/秒传校验用的源指纹串（不含内容，只含元数据，避免误判同名不同文件）。 */
    fun fingerprint(source: UploadSource): String = "${source.name}:${source.size}:${source.mimeType}"

    /** 续传检查点有效性：源文件换了或 uploadId 为空就重新签名，不复用旧分块。 */
    fun canResume(state: UploadResumeState?, source: UploadSource): Boolean =
        state != null && state.uploadId.isNotBlank() && state.sourceFingerprint == fingerprint(source)
}
