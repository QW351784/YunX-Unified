// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 upload 包
// Android 上传来源：SAF/OpenDocument + OpenableColumns，按区间开流，支持分块与秒传摘要。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/upload/UploadSource.kt (逐字移植 SAF 口径，minSdk 24)
// 说明: androidApp/platform/** 与 Manifest 归 AI-3，本文件是 core/androidMain 的 actual 侧实现。
package com.yunx.core.upload

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

class AndroidUploadSource(
    val uriValue: Uri,
    override val name: String,
    override val size: Long,
    override val mimeType: String,
    private val resolver: ContentResolver,
) : UploadSource {
    override val uri: String get() = uriValue.toString()

    override fun readRange(start: Long, length: Int): ByteArray {
        require(start >= 0 && length >= 0 && start + length <= size) { "上传区间越界" }
        open(resolver, start, start + length).use { input ->
            val out = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(out, read, length - read)
                if (n < 0) break
                read += n
            }
            if (read != length) throw UploadException("读取文件不完整：$name")
            return out
        }
    }

    /** 优先 FileChannel.position 定位；Provider 给不出可定位 fd 时退回重开流 + skip。 */
    private fun open(resolver: ContentResolver, start: Long, end: Long): InputStream {
        val descriptor = runCatching { resolver.openFileDescriptor(uriValue, "r") }.getOrNull()
        if (descriptor != null) {
            val stream = ParcelFileDescriptor.AutoCloseInputStream(descriptor)
            if (runCatching { stream.channel.position(start) }.isSuccess) return BoundedInputStream(stream, end - start)
            runCatching { stream.close() }
        }
        val raw = resolver.openInputStream(uriValue) ?: throw IOException("无法打开上传文件：$name")
        if (start > 0) {
            val buffer = ByteArray(SKIP_BUFFER)
            var remaining = start
            while (remaining > 0) {
                val read = raw.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) { runCatching { raw.close() }; throw IOException("读取文件不完整：$name") }
                remaining -= read
            }
        }
        return BoundedInputStream(raw, end - start)
    }

    companion object {
        private const val SKIP_BUFFER = 64 * 1024
        private val MIME_PATTERN = Regex("^[A-Za-z0-9.+-]+/[A-Za-z0-9.+-]+$")

        /** 把选择器返回的 uri 解析成上传来源；读不出大小返回 null（调用方跳过并提示）。 */
        fun resolve(resolver: ContentResolver, uri: Uri): AndroidUploadSource? {
            var name = uri.lastPathSegment.orEmpty()
            var size = -1L
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIndex = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex >= 0) name = c.getString(nameIndex) ?: name
                        val sizeIndex = c.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIndex >= 0 && !c.isNull(sizeIndex)) size = c.getLong(sizeIndex)
                    }
                }
            }
            if (size < 0) size = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
            if (size < 0) size = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(SKIP_BUFFER)
                    var total = 0L
                    while (true) { val read = input.read(buffer); if (read < 0) break; total += read }
                    total
                } ?: -1L
            }.getOrDefault(-1L)
            if (size < 0) return null
            val rawType = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
            val type = rawType.substringBefore(';').trim().takeIf { MIME_PATTERN.matches(it) } ?: "application/octet-stream"
            return AndroidUploadSource(uri, name.trim().ifBlank { "未命名文件" }, size, type, resolver)
        }
    }
}

/** 只允许读出前 remaining 字节：multipart / 固定长度请求体必须按声明长度收尾。 */
private class BoundedInputStream(source: InputStream, private var remaining: Long) : FilterInputStream(source) {
    override fun read(): Int {
        if (remaining <= 0) return -1
        val v = super.read()
        if (v >= 0) remaining--
        return v
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (remaining <= 0) return -1
        val n = super.read(b, off, minOf(len.toLong(), remaining).toInt())
        if (n > 0) remaining -= n
        return n
    }
    override fun skip(n: Long): Long {
        val s = super.skip(minOf(n, remaining))
        if (s > 0) remaining -= s
        return s
    }
    override fun available(): Int = minOf(super.available().toLong(), remaining).toInt()
}
