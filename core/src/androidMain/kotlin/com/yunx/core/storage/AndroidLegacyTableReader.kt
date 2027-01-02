// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Android 旧 Room 库只读表读取
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/db/ *、references/yunx_flutter/lib/data/auth/legacy_migrator.dart
package com.yunx.core.storage

import android.database.sqlite.SQLiteDatabase
import com.yunx.core.storage.migrations.LegacyTableReader

/** 只读打开旧 yunx.db；不删改老文件，解密失败由 LegacyMigrator 保留密文并标记账号失效。 */
class AndroidLegacyTableReader(path: String) : LegacyTableReader {
    private val db: SQLiteDatabase? = runCatching {
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)
    }.getOrNull()

    override fun tables(): Set<String> = runCatching {
        val out = LinkedHashSet<String>()
        db?.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null)?.use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        out
    }.getOrDefault(emptySet())

    override fun rows(table: String): List<Map<String, String>> = runCatching {
        val out = mutableListOf<Map<String, String>>()
        db?.rawQuery("SELECT * FROM \"${table.replace("\"", "")}\"", null)?.use { c ->
            val columns = c.columnNames
            while (c.moveToNext()) {
                val row = LinkedHashMap<String, String>()
                columns.indices.forEach { i -> c.getString(i)?.let { row[columns[i]] = it } }
                out.add(row)
            }
        }
        out
    }.getOrDefault(emptyList())

    override fun close() { runCatching { db?.close() } }
}
