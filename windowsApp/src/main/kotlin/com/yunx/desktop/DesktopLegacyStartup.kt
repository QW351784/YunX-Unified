// YunX-Unified (云析) · AGPL-3.0-or-later
// 桌面端启动时旧数据迁移入口：只读旧 SQLite/properties，幂等写入统一设置与 AccountStore。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
package com.yunx.desktop

import com.yunx.core.settings.YunXServices
import com.yunx.core.storage.JvmLegacyTableReader
import com.yunx.core.storage.migrations.LegacyOrigin
import com.yunx.core.storage.migrations.LegacySourceSet
import com.yunx.core.storage.migrations.LegacySources
import com.yunx.core.storage.migrations.MigrationReport
import com.yunx.desktop.platform.PlatformContext
import com.yunx.desktop.platform.log.PlatformLog
import java.io.File

object DesktopLegacyStartup {
    /** 必须在 PlatformContext.init() 与 DesktopPlatformBindings.bindAll() 之后调用。 */
    fun run(services: YunXServices): MigrationReport? = runCatching {
        val migrator = services.legacyMigrator
        migrator.readerFactory = { path -> JvmLegacyTableReader(path) }
        val home = File(System.getProperty("user.home") ?: ".")
        val data = PlatformContext.dataDir
        val db = PlatformContext.dbDir
        val extra = listOf(
            File(home, LegacySources.WINDOWS_HOME_DIR),
            File(PlatformContext.appRootDir, LegacySources.WINDOWS_PORTABLE_DIR),
        ).map { it.absolutePath }.distinct().filter { it != data.absolutePath && it != db.absolutePath }
        val source = LegacySourceSet(
            origin = LegacyOrigin.WINDOWS,
            databaseDir = db.absolutePath,
            prefsDir = data.absolutePath,
            extraDirs = extra,
        )
        migrator.runOnBoot(listOf(source))
    }.onFailure {
        PlatformLog.w("YunX-Migrate", "旧数据迁移失败（不阻断启动）：${it.message}")
    }.getOrNull()
}
