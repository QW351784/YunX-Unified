// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows/JVM 旧 SQLite 只读表读取
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/yunx_flutter/lib/data/auth/legacy_migrator.dart (sqlite3.open readOnly)
// references/YunX-Desktop/.../data/storage/StorageMigrator.kt (Class.forName("org.sqlite.JDBC"))
// 工具链: 用 java.sql.DriverManager + 反射加载 sqlite-jdbc，避免 core 编译期强依赖三方 jar。
package com.yunx.core.storage

import com.yunx.core.storage.migrations.LegacyTableReader
import java.sql.DriverManager

/** 只读打开旧库；驱动缺失或打不开时表现为「无表」，不抛给启动流程。 */
class JvmLegacyTableReader(path: String) : LegacyTableReader {
    private val connection = runCatching {
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:$path?mode=ro")
    }.getOrNull()

    override fun tables(): Set<String> {
        val conn = connection ?: return emptySet()
        return runCatching {
            conn.createStatement().use { st ->
                st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    val out = LinkedHashSet<String>()
                    while (rs.next()) out.add(rs.getString(1))
                    out
                }
            }
        }.getOrDefault(emptySet())
    }

    override fun rows(table: String): List<Map<String, String>> {
        val conn = connection ?: return emptyList()
        return runCatching {
            conn.createStatement().use { st ->
                st.executeQuery("SELECT * FROM \"${table.replace("\"", "")}\"").use { rs ->
                    val meta = rs.metaData
                    val out = mutableListOf<Map<String, String>>()
                    while (rs.next()) {
                        val row = LinkedHashMap<String, String>()
                        for (i in 1..meta.columnCount) {
                            rs.getString(i)?.let { row[meta.getColumnName(i)] = it }
                        }
                        out.add(row)
                    }
                    out
                }
            }
        }.getOrDefault(emptyList())
    }

    override fun close() { runCatching { connection?.close() } }
}
