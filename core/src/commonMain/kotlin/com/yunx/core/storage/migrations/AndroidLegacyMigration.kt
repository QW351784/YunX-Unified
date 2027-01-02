// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Android 原版数据迁移
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/db/ * (yunx.db)
// references/YunX/.../data/prefs/SettingsRepository.kt (SharedPreferences)
// references/YunX/.../AuthBackupManager.kt (.yunx / Keystore)
package com.yunx.core.storage.migrations

import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.KeyValueStorage

/**
 * Android 旧三件套：
 * ① databases/yunx.db（旧 Room 账号表，凭证 `yunx:v1:` 由 Keystore AAD 解密）
 * ② shared_prefs 的设置（键名与 Flutter 版一致，均由 SettingsSchemaMigration 统一）
 * ③ Keystore 凭证 / 认证备份 `.yunx`（PBKDF2+AES-GCM，交由 AI-1 的 AuthBackupManager 消费）
 *
 * 只读打开、不删改任何旧文件；解密失败保留密文并标记账号失效。
 */
class AndroidLegacyMigration(
    private val storage: KeyValueStorage,
    private val files: FileAccess,
    private val readerFactory: (String) -> LegacyTableReader,
    private val importer: (LegacyTableReader) -> OriginMigrationReport,
) {
    fun migrate(source: LegacySourceSet): OriginMigrationReport {
        val errors = mutableListOf<String>()
        val dbPath = "${source.databaseDir}/${LegacySources.ANDROID_DB}"
        var accounts = OriginMigrationReport(LegacyOrigin.ANDROID)
        if (files.exists(dbPath)) {
            val reader = readerFactory(dbPath)
            try {
                accounts = importer(reader).copy(origin = LegacyOrigin.ANDROID)
            } catch (t: Throwable) {
                errors.add("读取旧库失败：${t.message}")
            } finally {
                reader.close()
            }
        }
        val settings = try {
            LegacyPrefsImporter.importFile("${source.prefsDir}/${LegacySources.ANDROID_PREFS.substringAfterLast('/')}", files, storage)
        } catch (t: Throwable) {
            errors.add("读取 SharedPreferences 失败：${t.message}"); 0
        }
        val backups = (listOf(source.prefsDir, source.databaseDir) + source.extraDirs)
            .map { "$it/${LegacySources.ANDROID_AUTH_BACKUP}" }.count { files.exists(it) }
        return accounts.copy(settingsMigrated = settings, backupFiles = backups, errors = errors)
    }
}
