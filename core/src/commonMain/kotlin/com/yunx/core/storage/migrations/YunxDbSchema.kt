// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — yunx.db schema / DAO 迁移框架
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/db/ * (yunx.db、HistoryMigrationTest)
// references/yunx_flutter/lib/data/db/app_database.dart (settings / meta_entries 表)
// references/YunX-Desktop/.../DbKeyStore.kt
package com.yunx.core.storage.migrations

/** 数据库执行抽象：Android Room/SQLite、Windows sqlite-jdbc 各自实现。 */
interface DbExecutor {
    fun execute(sql: String)
    fun query(sql: String): List<Map<String, String>>
    fun userVersion(): Int
    fun setUserVersion(version: Int)
}

/** 一版迁移：只做结构变更，不做业务数据搬运（业务迁移由 LegacyMigrator 负责）。 */
data class DbMigration(val from: Int, val to: Int, val description: String, val sql: List<String>)

object YunxDbSchema {
    const val LATEST_VERSION = 4

    /** 融合后的统一表：settings / meta_entries / accounts / history / bookmarks / announcements / download_tasks。 */
    val MIGRATIONS: List<DbMigration> = listOf(
        DbMigration(0, 1, "建库：统一设置表与元信息表", listOf(
            "CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS meta_entries (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)",
        )),
        DbMigration(1, 2, "账号/历史/收藏（AI-1 业务表由本骨架预建，字段与契约一致）", listOf(
            "CREATE TABLE IF NOT EXISTS accounts (id TEXT PRIMARY KEY NOT NULL, platform TEXT NOT NULL, nickname TEXT NOT NULL DEFAULT '', kind TEXT NOT NULL, credential TEXT NOT NULL, remark TEXT NOT NULL DEFAULT '', is_primary INTEGER NOT NULL DEFAULT 0, invalid INTEGER NOT NULL DEFAULT 0, sort_order INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS history (id TEXT PRIMARY KEY NOT NULL, kind TEXT NOT NULL, platform TEXT NOT NULL DEFAULT '', title TEXT NOT NULL DEFAULT '', link TEXT NOT NULL, created_at INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS bookmarks (id TEXT PRIMARY KEY NOT NULL, category TEXT NOT NULL DEFAULT '', title TEXT NOT NULL DEFAULT '', link TEXT NOT NULL, pinned INTEGER NOT NULL DEFAULT 0)",
        )),
        DbMigration(2, 3, "公告已读/下载任务调试事件（AI-4 消费）", listOf(
            "CREATE TABLE IF NOT EXISTS announcement_reads (id TEXT PRIMARY KEY NOT NULL, read_at INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS download_events (id INTEGER PRIMARY KEY AUTOINCREMENT, task_id TEXT NOT NULL, event TEXT NOT NULL, detail TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL DEFAULT 0)",
        )),
        DbMigration(3, 4, "设置 schema 版本列与索引", listOf(
            "CREATE INDEX IF NOT EXISTS idx_history_created_at ON history(created_at)",
            "CREATE INDEX IF NOT EXISTS idx_download_events_task ON download_events(task_id)",
            "ALTER TABLE settings ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0",
        )),
    )

    /** 顺序升级；缺版本/回退版本抛错由调用方捕获并记录诊断日志。 */
    fun upgrade(db: DbExecutor): UpgradeReport {
        val from = db.userVersion().coerceAtLeast(0)
        require(from <= LATEST_VERSION) { "数据库版本($from)高于当前应用支持版本($LATEST_VERSION)" }
        val applied = mutableListOf<Int>()
        for (m in MIGRATIONS.filter { it.from >= from }) {
            m.sql.forEach { db.execute(it) }
            db.setUserVersion(m.to)
            applied.add(m.to)
        }
        return UpgradeReport(from, applied.lastOrNull() ?: from, applied)
    }

    /** DAO 契约：设置表与 meta 表（旧三端迁移标记读写共用）。 */
    interface SettingsDao {
        fun all(): Map<String, String>
        fun upsert(key: String, value: String)
        fun delete(key: String)
    }
    interface MetaDao {
        fun read(key: String): String?
        fun write(key: String, value: String)
    }
}

data class UpgradeReport(val fromVersion: Int, val toVersion: Int, val appliedVersions: List<Int>) {
    val changed: Boolean get() = appliedVersions.isNotEmpty()
}
