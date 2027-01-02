// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Flutter 版旧数据迁移
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/yunx_flutter/lib/data/auth/legacy_migrator.dart
// references/yunx_flutter/lib/data/settings/app_settings.dart
// references/yunx_flutter/lib/data/backup/ *
package com.yunx.core.storage.migrations

import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.KeyValueStorage

/**
 * Flutter 版三件套：旧 Room 账号表（12 张规格）、FlutterSharedPreferences、`.yunx` 认证备份。
 * 与 Android 版共用 [LegacySources.TABLE_SPECS] 与 [LegacyPrefsImporter]，
 * 差别只在来源路径与备份文件名口径；幂等标记由 LegacyMigrator 按来源独立维护。
 */
class FlutterLegacyMigration(
    private val storage: KeyValueStorage,
    private val files: FileAccess,
    private val readerFactory: (String) -> LegacyTableReader,
    private val importer: (LegacyTableReader) -> OriginMigrationReport,
) {
    fun migrate(source: LegacySourceSet): OriginMigrationReport {
        val errors = mutableListOf<String>()
        val dbPath = "${source.databaseDir}/${LegacySources.FLUTTER_DB}"
        var accounts = OriginMigrationReport(LegacyOrigin.FLUTTER)
        if (files.exists(dbPath)) {
            val reader = readerFactory(dbPath)
            try {
                accounts = importer(reader).copy(origin = LegacyOrigin.FLUTTER)
            } catch (t: Throwable) {
                errors.add("读取旧库失败：${t.message}")
            } finally {
                reader.close()
            }
        }
        val settings = try {
            // Flutter 的 settings 存在 Drift 表里；若同时导出了 XML 偏好，也一并读入
            val xml = LegacyPrefsImporter.importFile("${source.prefsDir}/${LegacySources.FLUTTER_PREFS.substringAfterLast('/')}", files, storage)
            val drift = runCatching { readDriftSettings(source.databaseDir) }.getOrDefault(0)
            xml + drift
        } catch (t: Throwable) {
            errors.add("读取 Preference 失败：${t.message}"); 0
        }
        val backups = (listOf(source.prefsDir, source.databaseDir) + source.extraDirs)
            .map { "$it/${LegacySources.FLUTTER_AUTH_BACKUP}" }.count { files.exists(it) }
        return accounts.copy(settingsMigrated = settings, backupFiles = backups, errors = errors)
    }

    /** 从 Drift 导出的 settings 文本快照读 key=value（真实工程由 LegacyTableReader 查询 settings 表）。 */
    private fun readDriftSettings(dbDir: String): Int {
        val path = "$dbDir/settings_snapshot.properties"
        return LegacyPrefsImporter.importFile(path, files, storage)
    }
}
