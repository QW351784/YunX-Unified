/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * 多线程直写进度清单（与 `.yunx-*.part` 同目录）：
 * - `.plan`：`total / chunks / chunkSize`，恢复时校验分片计划是否可复用；
 * - `.done`：每行 `chunkIndex sha256hex`，只记录**完整分片**。
 *
 * 恢复时逐片重读校验 SHA-256，能发现「清单已写但数据未落盘/被截断」的坏片。
 */
object DirectPartManifest {

    data class Plan(val total: Long, val chunkCount: Int, val chunkSize: Long)

    fun writePlan(part: File, plan: Plan): Boolean = runCatching {
        val tmp = File(part.absolutePath + ".plan.tmp")
        tmp.writeText("total=${plan.total}\nchunks=${plan.chunkCount}\nchunkSize=${plan.chunkSize}\n")
        val target = DownloadPathPolicy.directPlanFile(part)
        target.delete()
        if (!tmp.renameTo(target)) {
            target.writeText(tmp.readText()); tmp.delete()
        }
        true
    }.getOrDefault(false)

    fun readPlan(part: File): Plan? = runCatching {
        val file = DownloadPathPolicy.directPlanFile(part)
        if (!file.isFile) return null
        val map = file.readLines()
            .mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 } }
            .associate { it[0].trim() to it[1].trim() }
        val total = map["total"]?.toLongOrNull() ?: return null
        val chunks = map["chunks"]?.toIntOrNull() ?: return null
        val chunkSize = map["chunkSize"]?.toLongOrNull() ?: return null
        if (total <= 0 || chunks <= 0 || chunkSize <= 0) null else Plan(total, chunks, chunkSize)
    }.getOrNull()

    fun readDone(part: File): Map<Int, String> = runCatching {
        val file = DownloadPathPolicy.directDoneFile(part)
        if (!file.isFile) return emptyMap()
        val out = HashMap<Int, String>()
        file.forEachLine { line ->
            val pieces = line.trim().split(' ', limit = 2)
            if (pieces.size == 2) {
                val idx = pieces[0].toIntOrNull()
                val hex = pieces[1].trim()
                if (idx != null && idx >= 0 && hex.length == 64) out[idx] = hex
            }
        }
        out
    }.getOrDefault(emptyMap())

    @Synchronized
    fun appendDone(part: File, index: Int, hash: String) {
        runCatching {
            FileOutputStream(DownloadPathPolicy.directDoneFile(part), true).use { out ->
                out.write("$index $hash\n".toByteArray())
                out.flush()
            }
        }.onFailure {
            DownloadDebugLog.record(0, "manifest", "写进度清单失败: ${it.message}")
        }
    }

    @Synchronized
    fun rewriteDone(part: File, entries: Map<Int, String>) {
        runCatching {
            val tmp = File(part.absolutePath + ".done.tmp")
            tmp.bufferedWriter().use { w ->
                entries.toSortedMap().forEach { (i, h) -> w.write("$i $h\n") }
            }
            val target = DownloadPathPolicy.directDoneFile(part)
            target.delete()
            if (!tmp.renameTo(target)) {
                target.writeText(tmp.readText()); tmp.delete()
            }
        }
    }

    /** 读取文件指定区间的 SHA-256（恢复/提交前校验用）；读取不完整返回 null。 */
    fun hashRange(file: File, start: Long, length: Long): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(1024 * 1024)
            var remaining = length
            while (remaining > 0) {
                val read = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (read <= 0) break
                digest.update(buf, 0, read)
                remaining -= read
            }
            if (remaining != 0L) return null
        }
        DigestUtil.hex(digest.digest())
    }.getOrNull()

    /**
     * 校验 `.done` 清单里每片是否真的完整落盘：重算区间 SHA-256，
     * 返回通过校验的分片索引集合（坏片/缺片会被剔除，需要重下）。
     */
    fun verifyDone(part: File, plan: Plan, done: Map<Int, String>): Set<Int> {
        if (!part.isFile || part.length() < plan.total) return emptySet()
        val ok = LinkedHashSet<Int>()
        for (i in 0 until plan.chunkCount) {
            val recorded = done[i] ?: continue
            val start = i.toLong() * plan.chunkSize
            val end = minOf(plan.total - 1, start + plan.chunkSize - 1)
            if (end < start) continue
            val actual = hashRange(part, start, end - start + 1) ?: continue
            if (actual.equals(recorded, ignoreCase = true)) ok += i
        }
        return ok
    }

    fun chunkRange(plan: Plan, index: Int): LongRange {
        val start = index.toLong() * plan.chunkSize
        val end = minOf(plan.total - 1, start + plan.chunkSize - 1)
        return start..end
    }

    fun planFor(total: Long, chunkSize: Long): Plan {
        val size = chunkSize.coerceAtLeast(64 * 1024)
        val count = ((total + size - 1) / size).toInt().coerceAtLeast(1)
        return Plan(total, count, size)
    }
}
