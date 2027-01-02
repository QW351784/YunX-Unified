// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows 桌面版旧数据迁移
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../AppContext.kt、data/storage/StorageMigrator.kt、docs/BUILD.md
package com.yunx.core.storage.migrations

import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.KeyValueStorage

/**
 * 桌面版三处旧数据：
 * ① `%USERPROFILE%\.yunx-desktop`（java.util.prefs 导出的 .properties）
 * ② 便携版 `data/`（yunx.db + credential.key + cache）
 * ③ 旧注册表迁移出的 `.properties`（只取 [LegacySources.WINDOWS_PROPERTY_KEYS] 白名单）
 *
 * ★ 两次启动校验：这里只写偏好，不做文件删除/搬迁；搬迁由 StorageMigrator 单独执行并由下次启动清理。
 */
class WindowsLegacyMigration(
    private val storage: KeyValueStorage,
    private val files: FileAccess,
    private val readerFactory: (String) -> LegacyTableReader = { EmptyLegacyTableReader },
    private val importer: (LegacyTableReader) -> OriginMigrationReport = { OriginMigrationReport(LegacyOrigin.WINDOWS) },
) {
    fun migrate(source: LegacySourceSet): OriginMigrationReport {
        val errors = mutableListOf<String>()
        var settings = 0
        val candidates = listOf(
            "${source.prefsDir}/${LegacySources.WINDOWS_PROPERTIES}",
            "${source.databaseDir}/${LegacySources.WINDOWS_PROPERTIES}",
        ) + source.extraDirs.map { "$it/${LegacySources.WINDOWS_PROPERTIES}" }
        candidates.forEach { path ->
            val text = files.readText(path) ?: return@forEach
            val values = LegacyPrefsImporter.fromProperties(text)
                .filterKeys { it in LegacySources.WINDOWS_PROPERTY_KEYS || it.startsWith("download_threads_") }
            settings += LegacyPrefsImporter.apply(values, storage)
        }
        // 三目录配置的旧键（AppContext.KEY_DB_DIR / KEY_CACHE_DIR）
        listOf("db_dir", "cache_dir", "download_dir" ).forEach { key ->
            val text = files.readText("${source.prefsDir}/$key.txt") ?: return@forEach
            if (storage.read(key) == null) { storage.write(key, text.trim()); settings++ }
        }
        val portableDb = "${source.databaseDir}/${LegacySources.WINDOWS_PORTABLE_DIR}/${LegacySources.WINDOWS_DB}"
        val dbCandidates = listOf(
            portableDb,
            "${source.databaseDir}/${LegacySources.WINDOWS_DB}",
        ) + source.extraDirs.map { "$it/${LegacySources.WINDOWS_DB}" }
        var imported = 0
        var invalid = 0
        var skipped = 0
        var backupFiles = 0
        dbCandidates.filter { files.exists(it) }.forEach { dbPath ->
            backupFiles++
            try {
                val reader = readerFactory(dbPath)
                try {
                    val report = importer(reader)
                    imported += report.imported
                    invalid += report.invalid
                    skipped += report.skipped
                    errors += report.errors
                } finally {
                    runCatching { reader.close() }
                }
            } catch (t: Throwable) {
                errors += "旧库读取失败（$dbPath）：${t.message ?: t.toString()}"
            }
        }
        if (files.exists("${source.databaseDir}/${LegacySources.WINDOWS_KEY}")) backupFiles++
        return OriginMigrationReport(
            LegacyOrigin.WINDOWS,
            imported = imported,
            invalid = invalid,
            skipped = skipped,
            settingsMigrated = settings,
            backupFiles = backupFiles,
            errors = errors,
        )
    }
}
