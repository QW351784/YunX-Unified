// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows/JVM 文件访问
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../data/storage/StorageMigrator.kt、AppContext.kt
package com.yunx.core.storage

import java.io.File

/** 用 java.io.File 实现统一 FileAccess；路径约定用 '/'（Windows 同样接受）。 */
class JvmFileAccess : FileAccess {
    private fun f(path: String) = File(path)
    override fun exists(path: String) = f(path).exists()
    override fun isDirectory(path: String) = f(path).isDirectory
    override fun isFile(path: String) = f(path).isFile
    override fun mkdirs(path: String) = f(path).let { it.isDirectory || it.mkdirs() }
    override fun readText(path: String): String? = f(path).takeIf { it.isFile }?.readText(Charsets.UTF_8)
    override fun readBytes(path: String): ByteArray? = f(path).takeIf { it.isFile }?.readBytes()
    override fun writeText(path: String, text: String) {
        val file = f(path)
        file.parentFile?.mkdirs()
        file.writeText(text, Charsets.UTF_8)
    }
    override fun appendText(path: String, text: String) {
        val file = f(path)
        file.parentFile?.mkdirs()
        file.appendText(text, Charsets.UTF_8)
    }
    override fun copy(from: String, to: String): Boolean = runCatching {
        f(to).parentFile?.mkdirs()
        f(from).copyTo(f(to), overwrite = true)
        true
    }.getOrDefault(false)
    override fun move(from: String, to: String): Boolean = runCatching {
        f(to).parentFile?.mkdirs()
        f(to).delete()
        f(from).renameTo(f(to)) || copy(from, to).also { if (it) f(from).delete() }
    }.getOrDefault(false)
    override fun delete(path: String): Boolean = runCatching { f(path).delete() }.getOrDefault(false)
    override fun size(path: String) = f(path).length()
    override fun lastModified(path: String) = f(path).lastModified()
    override fun list(path: String): List<FileEntry> {
        val base = path.trimEnd('/')
        return f(path).listFiles()?.map {
            FileEntry("$base/${it.name}", it.name, if (it.isDirectory) 0 else it.length(), it.isDirectory, it.lastModified())
        }?.sortedBy { it.path }.orEmpty()
    }
}
