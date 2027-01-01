/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import java.io.File

/**
 * 下载路径与文件名策略（纯函数，Android / Windows / 单测共用）。
 * 所有任务文件名都必须经 [sanitizeName] + [safeRelativePath]，防止路径穿越。
 */
object DownloadPathPolicy {

    private val ILLEGAL = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
    private const val MAX_SEGMENT_CHARS = 120
    private const val MAX_PATH_CHARS = 240
    private val WINDOWS_RESERVED = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )

    data class SafePath(val fileName: String, val relativeDirectory: String) {
        /** 相对保存目录的完整路径（`目录/文件名`） */
        val relativePath: String
            get() = if (relativeDirectory.isBlank()) fileName else "$relativeDirectory/$fileName"
    }

    fun sanitizeName(raw: String, fallback: String = "download.bin"): String {
        var name = raw.trim().replace(ILLEGAL, "_")
        while (name.startsWith(".") && name.trim('.', ' ').isNotEmpty()) {
            // 允许 ".env" 一类普通点文件？下载场景禁首点避免生成隐藏文件/相对路径伪名
            name = name.drop(1)
        }
        name = name.trim().trimEnd('.', ' ')
        if (name.isEmpty()) name = fallback
        val dot = name.lastIndexOf('.')
        val stemRaw = if (dot > 0) name.substring(0, dot) else name
        val extRaw = if (dot > 0) name.substring(dot) else ""
        val stem = if (stemRaw.uppercase() in WINDOWS_RESERVED) "${stemRaw}_" else stemRaw
        val ext = extRaw.take(16)
        val maxStem = (MAX_SEGMENT_CHARS - ext.length).coerceAtLeast(8)
        val clipped = if (stem.length > maxStem) stem.take(maxStem) else stem
        return (clipped + ext).ifBlank { fallback }
    }

    /**
     * 把可能的相对路径（来自网盘分享目录）规范化到保存根内：
     * - 绝对路径、`..`、`.` 段一律拒绝（返回 null）；
     * - 以 `/` 结尾表示只给目录：文件名回退 [fallbackName]；
     * - 每段都过 [sanitizeName]；整条路径限长 240 字符。
     */
    fun sanitize(relativePath: String, fallbackName: String = "download.bin"): SafePath? {
        val normalized = relativePath.replace('\\', '/')
        if (normalized.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(normalized)) return null
        val rawParts = normalized.split('/')
        if (rawParts.any { it.trim() == "." || it.trim() == ".." }) return null
        val dirOnly = normalized.endsWith("/") || rawParts.last().isBlank()
        val parts = rawParts.filter { it.isNotBlank() }
        if (parts.isEmpty()) return SafePath(sanitizeName(fallbackName), "")
        val dirParts = if (dirOnly) parts else parts.dropLast(1)
        val fileName = sanitizeName(if (dirOnly) fallbackName else parts.last(), sanitizeName(fallbackName))
        val cleanDir = dirParts.joinToString("/") { sanitizeName(it, "folder") }
        val relative = if (cleanDir.isBlank()) fileName else "$cleanDir/$fileName"
        val clippedDir = if (relative.length > MAX_PATH_CHARS) {
            cleanDir.split('/').takeWhile { it.isNotEmpty() }.joinToString("/")
        } else cleanDir
        return SafePath(fileName, clippedDir)
    }

    /**
     * 在 [dir] 内为新文件挑选不覆盖已有文件的最终路径：
     * 若 `name.ext` 已存在，依次尝试 `name (1).ext`、`name (2).ext`…；空文件视为可用。
     * 带相对目录时保持目录层级。返回绝对文件。
     */
    fun uniqueTarget(dir: File, relativePath: String, fallbackName: String = "download.bin"): File {
        val safe = sanitize(relativePath, fallbackName) ?: SafePath(sanitizeName(fallbackName), "")
        val root = dir.absoluteFile
        val targetDir = File(root, safe.relativeDirectory).absoluteFile
        require(targetDir.path == root.path || targetDir.path.startsWith(root.path + File.separator)) {
            "目标目录越界: $relativePath"
        }
        targetDir.mkdirs()
        val name = safe.fileName
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var candidate = File(targetDir, name)
        var i = 1
        while (candidate.exists() && candidate.length() > 0L) {
            candidate = File(targetDir, "$stem ($i)$ext")
            i++
        }
        return candidate
    }

    /** 进度/断点临时文件：`.part`（单流）或分片目录（多线程）。 */
    fun partFile(target: File): File = File(target.parentFile, ".${target.name}.yunx-part")

    /** 单流直写模式用：`.yunx-<name>.part` + `.plan` + `.done`。 */
    fun directPartFile(target: File): File = File(target.parentFile, ".yunx-${target.name}.part")
    fun directPlanFile(part: File): File = File(part.absolutePath + ".plan")
    fun directDoneFile(part: File): File = File(part.absolutePath + ".done")
    fun metaFile(target: File): File = File(target.parentFile, ".${target.name}.yunx-meta.json")
}
