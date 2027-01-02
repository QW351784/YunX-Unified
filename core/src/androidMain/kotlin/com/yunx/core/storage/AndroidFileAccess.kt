// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Android 文件访问
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/db/ *、references/YunX-Desktop/.../StorageMigrator.kt（口径一致）
// 说明: SAF/MediaStore 的 Uri 读写归 AI-3 平台接口，此处只处理应用私有目录的普通 File 路径。
package com.yunx.core.storage

import java.io.File

class AndroidFileAccess : FileAccess {
    private fun f(path: String) = File(path)
    override fun exists(path: String) = f(path).exists()
    override fun isDirectory(path: String) = f(path).isDirectory
    override fun isFile(path: String) = f(path).isFile
    override fun mkdirs(path: String) = f(path).let { it.isDirectory || it.mkdirs() }
    override fun readText(path: String): String? = f(path).takeIf { it.isFile }?.readText(Charsets.UTF_8)
    override fun readBytes(path: String): ByteArray? = f(path).takeIf { it.isFile }?.readBytes()
    override fun writeText(path: String, text: String) { f(path).apply { parentFile?.mkdirs() }.writeText(text, Charsets.UTF_8) }
    override fun appendText(path: String, text: String) { f(path).apply { parentFile?.mkdirs() }.appendText(text, Charsets.UTF_8) }
    override fun copy(from: String, to: String): Boolean = runCatching { f(to).parentFile?.mkdirs(); f(from).copyTo(f(to), overwrite = true); true }.getOrDefault(false)
    override fun move(from: String, to: String): Boolean = copy(from, to).also { if (it) delete(from) }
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
