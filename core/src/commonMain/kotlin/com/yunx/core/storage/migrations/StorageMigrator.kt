// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 储存目录搬迁（设置 → 储存目录）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../data/storage/StorageMigrator.kt (四条准则)
package com.yunx.core.storage.migrations

import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.FileEntry
import com.yunx.core.storage.KeyValueStorage
import com.yunx.core.storage.StorageKind
import com.yunx.core.storage.StorageNames

/** 搬迁结果：拷贝文件数/字节数/跳过项/自愈项。 */
data class StorageMoveReport(
    val copiedFiles: Int,
    val copiedBytes: Long,
    val skipped: List<String>,
    val selfHealingEntries: Int = 0,
) {
    val skippedCount: Int get() = skipped.size
}

/**
 * 四类准则（与上游一致）：
 * 1. 只拷贝、不删除：旧目录被本进程占用，记「待清理」交给下次启动；
 * 2. 目标必须干净：数据库目标已存在 yunx.db 一律拒绝；
 * 3. 失败不切配置：任何一步失败保留旧配置（由调用方在成功后才写 settings）；
 * 4. 只搬属于本应用的内容：共享位置只搬自有顶层条目，目标在源内部时整棵跳过避免自我递归。
 */
class StorageMigrator(
    private val files: FileAccess,
    private val storage: KeyValueStorage,
    /** WAL checkpoint 回调（Android SQLite / Windows sqlite-jdbc 各自实现，失败不抛）。 */
    private val checkpoint: (String) -> Unit = {},
) {
    fun checkWritable(target: String): String? {
        if (!files.exists(target) && !files.mkdirs(target)) return "无法创建目录：$target"
        if (!files.isDirectory(target)) return "目标不是目录：$target"
        val probe = "$target/.yunx-write-test"
        return try {
            files.writeText(probe, "ok")
            files.delete(probe)
            null
        } catch (t: Throwable) { "该目录不可写：$target" }
    }

    fun checkDatabaseTarget(target: String): String? {
        if (files.isFile("$target/${StorageNames.DB_FILE}")) return "目标目录已存在数据库文件（yunx.db），请换一个空目录"
        return checkWritable(target)
    }

    /** 数据库目录：先 checkpoint 再拷 yunx.db/-wal/-shm + credential.key（密钥必须跟着库走）。 */
    fun migrateDatabase(source: String, target: String): StorageMoveReport {
        checkpoint(source)
        val names = listOf(StorageNames.DB_FILE, "${StorageNames.DB_FILE}-wal", "${StorageNames.DB_FILE}-shm", StorageNames.KEY_FILE)
        files.mkdirs(target)
        var count = 0
        var bytes = 0L
        val skipped = mutableListOf<String>()
        names.forEach { name ->
            val from = "$source/$name"
            if (!files.isFile(from)) return@forEach
            val ok = runCatching { files.copy(from, "$target/$name") }.getOrDefault(false)
            if (ok) { count++; bytes += files.size("$target/$name") } else skipped.add(name)
        }
        require(files.isFile("$target/${StorageNames.DB_FILE}")) { "拷贝后未在目标目录找到 yunx.db" }
        return StorageMoveReport(count, bytes, skipped)
    }

    /** 缓存目录：整棵树快照后拷贝；只搬自有条目（共享位置时）。 */
    fun migrateCache(source: String, target: String, sharedLocation: Boolean = false): StorageMoveReport =
        copyTree(source, target, sharedLocation)

    private fun copyTree(source: String, target: String, onlyOwned: Boolean): StorageMoveReport {
        files.mkdirs(target)
        var count = 0
        var bytes = 0L
        var healing = 0
        val skipped = mutableListOf<String>()
        val sourceRoot = norm(source)
        val targetRoot = norm(target)
        val targetInsideSource = targetRoot.startsWith("$sourceRoot/")
        // ★ 先快照再拷贝：遍历期间新写出的文件不进入本次搬迁
        val snapshot = files.walk(sourceRoot).toMutableList()
        if (onlyOwned) {
            snapshot.retainAll { entry -> topLevelName(entry, sourceRoot)?.let { LegacySources.isOwnedCacheEntry(it) } ?: false }
        }
        snapshot.forEach { entry ->
            val path = norm(entry.path)
            val relative = path.removePrefix("$sourceRoot/")
            if (relative == path || relative.isEmpty() || relative.startsWith("..")) return@forEach
            if (LegacySources.SELF_HEALING_NAMES.any { relative == it || relative.startsWith("$it/") }) {
                healing++
                return@forEach
            }
            if (targetInsideSource && (path == targetRoot || path.startsWith("$targetRoot/"))) return@forEach
            val destination = "$targetRoot/$relative"
            if (entry.isDirectory) {
                runCatching { files.mkdirs(destination) }
                return@forEach
            }
            val ok = runCatching {
                val parent = destination.substringBeforeLast('/')
                files.mkdirs(parent)
                files.copy(path, destination)
            }.getOrDefault(false)
            if (ok) { count++; bytes += files.size(destination) } else skipped.add(relative)
        }
        return StorageMoveReport(count, bytes, skipped, healing)
    }

    /** 记录「旧位置待清理」，由下次启动删除（本进程还占着旧文件）。 */
    fun rememberCleanup(kind: StorageKind, oldDir: String) {
        storage.write("migrated_from.${kind.name.lowercase()}", oldDir)
    }
    fun pendingCleanup(kind: StorageKind): String? = storage.read("migrated_from.${kind.name.lowercase()}")

    /** 下次启动清理：只删本应用自有条目，共享位置绝不整棵删除。 */
    fun cleanupPending(kind: StorageKind): Int {
        val dir = pendingCleanup(kind) ?: return 0
        var n = 0
        files.list(norm(dir)).forEach { entry: FileEntry ->
            if (LegacySources.isOwnedCacheEntry(entry.name) && files.delete(entry.path)) n++
        }
        storage.remove("migrated_from.${kind.name.lowercase()}")
        return n
    }

    private fun norm(path: String) = path.trimEnd('/').ifEmpty { "/" }
    private fun topLevelName(entry: FileEntry, sourceRoot: String): String? =
        norm(entry.path).removePrefix("$sourceRoot/").substringBefore('/').takeIf { it.isNotEmpty() }
}
