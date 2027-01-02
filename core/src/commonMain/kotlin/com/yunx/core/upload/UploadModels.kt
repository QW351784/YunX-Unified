// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 upload 包
// 上传统一模型：来源 / 阶段 / 进度 / 结果 / 取消令牌，两端共用。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/upload/{UploadRunner,UploadSource,UploadIo}.kt
// references/yunx_flutter/lib/data/upload/upload_models.dart、upload_runner.dart
package com.yunx.core.upload

/** 选中的本地文件；只存元数据与定位符，绝不缓存整文件字节。 */
interface UploadSource {
    val uri: String
    val name: String
    val size: Long
    val mimeType: String
    /** 读取 [start, start+length) 区间；平台实现用 SAF FileChannel / RandomAccessFile 定位。 */
    fun readRange(start: Long, length: Int): ByteArray
    /** 若来源直接对应本地文件则返回绝对路径；旧版网盘上传 API 可零拷贝复用之。 */
    fun localPath(): String? = null
}

/** 简单内存来源，主要用于单测与桌面端小文件；大文件走平台 UploadSource。 */
class BytesUploadSource(
    override val uri: String,
    override val name: String,
    private val bytes: ByteArray,
    override val mimeType: String = "application/octet-stream",
) : UploadSource {
    override val size: Long get() = bytes.size.toLong()
    override fun readRange(start: Long, length: Int): ByteArray {
        require(start >= 0 && length >= 0 && start + length <= size) { "上传区间越界" }
        return bytes.copyOfRange(start.toInt(), start.toInt() + length)
    }
}

/** 与 Android UploadPhase / Flutter UploadPhase 对齐。 */
enum class UploadPhase { PREPARING, UPLOADING, FINISHING }

data class UploadProgress(
    val index: Int,
    val count: Int,
    val name: String,
    val sent: Long,
    val size: Long,
    val phase: UploadPhase,
    val cancelling: Boolean = false,
) {
    val fraction: Float get() = if (size <= 0) 0f else (sent.toFloat() / size).coerceIn(0f, 1f)
}

/** 一批上传的收尾结果：ViewModel 用它拼提示文案并决定是否刷新列表。 */
data class UploadOutcome(val uploaded: Int, val failed: Int, val cancelled: Boolean, val error: String? = null)

/** 单文件上传结果。 */
data class UploadResult(val success: Boolean, val fileId: String? = null, val error: String? = null) {
    companion object {
        fun failure(message: String) = UploadResult(false, error = message)
        fun success(fileId: String? = null) = UploadResult(true, fileId)
    }
}

class UploadException(message: String, val cancelled: Boolean = false) : RuntimeException(message)

/** 取消令牌：读循环和 HTTP 流都检查它；重复 cancel 只触发一次监听。 */
class UploadCancelToken {
    @Volatile
    private var cancelled = false
    private val listeners = mutableListOf<() -> Unit>()
    val isCancelled: Boolean get() = cancelled

    fun addListener(listener: () -> Unit) {
        if (cancelled) { runCatching { listener() }; return }
        synchronized(listeners) { listeners.add(listener) }
    }

    fun cancel() {
        if (cancelled) return
        cancelled = true
        val snapshot = synchronized(listeners) { listeners.toList().also { listeners.clear() } }
        snapshot.forEach { runCatching { it() } }
    }

    fun throwIfCancelled() {
        if (cancelled) throw UploadException("已取消上传", cancelled = true)
    }
}

/** 单调时钟端口：进度节流可单测，不依赖系统时间。 */
fun interface UploadClock { fun nowMs(): Long }
