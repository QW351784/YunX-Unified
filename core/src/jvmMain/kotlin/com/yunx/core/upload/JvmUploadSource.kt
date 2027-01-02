// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 upload 包
// Windows 桌面端上传来源：File + RandomAccessFile 按区间读，不整文件载入内存。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/upload/UploadSource.kt (SAF 区间读口径)
// references/yunx_flutter/lib/data/upload/upload_picker.dart (桌面选择文件元数据)
package com.yunx.core.upload

import java.io.File
import java.io.RandomAccessFile

class JvmUploadSource(private val file: File, override val mimeType: String = guessMime(file.name)) : UploadSource {
    override val uri: String get() = file.toURI().toString()
    override val name: String get() = file.name
    override val size: Long get() = file.length()

    override fun localPath(): String = file.absolutePath

    override fun readRange(start: Long, length: Int): ByteArray {
        require(start >= 0 && length >= 0 && start + length <= size) { "上传区间越界" }
        val out = ByteArray(length)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            var read = 0
            while (read < length) {
                val n = raf.read(out, read, length - read)
                if (n < 0) break
                read += n
            }
            if (read != length) throw UploadException("读取文件不完整：$name")
        }
        return out
    }

    companion object {
        fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "txt", "md", "log" -> "text/plain"
            else -> "application/octet-stream"
        }

        /** 桌面文件选择器结果 → 上传来源；过滤不可读/目录/零字节不可判定项。 */
        fun resolve(path: String): JvmUploadSource? {
            val f = runCatching { File(path) }.getOrNull() ?: return null
            return if (f.isFile && f.canRead()) JvmUploadSource(f) else null
        }
    }
}
