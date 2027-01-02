// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 三目录与储存预设
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../data/storage/StorageMigrator.kt (StoragePreset)
// references/YunX-Desktop/.../AppContext.kt (KEY_DB_DIR / KEY_CACHE_DIR)
package com.yunx.core.storage

/** 储存目录三个预设。 */
enum class StoragePreset { DEFAULT, APP_DIR, CUSTOM }

/** 三目录配置：空串表示平台默认位置；改动需重启生效（启动时只读一次）。 */
data class StoragePaths(
    val downloadDir: String = "",
    val cacheDir: String = "",
    val dbDir: String = "",
    val preset: StoragePreset = StoragePreset.DEFAULT,
) {
    fun dirFor(kind: StorageKind): String = when (kind) {
        StorageKind.DOWNLOAD -> downloadDir
        StorageKind.CACHE -> cacheDir
        StorageKind.DB -> dbDir
    }
}
enum class StorageKind { DOWNLOAD, CACHE, DB }

/** 诊断日志目录名 / 运行日志 / 崩溃留痕目录，两端一致。 */
object StorageNames {
    const val DIAGNOSTIC_DIR = "diagnostic_logs"
    const val APP_LOG = "yunx-unified.log"
    const val APP_LOG_BACKUP = "yunx-unified.1.log"
    const val CRASH_DIR = "jvm-crash"
    const val DB_FILE = "yunx.db"
    const val KEY_FILE = "credential.key"
}

/** 数据库密钥封装档位（只保护密钥，库内凭证列本来就是 AES 密文）。 */
enum class DbEncryptionLevel(val id: String, val labelKey: String, val supported: Boolean = true) {
    LOOSE("loose", "settings_db_level_loose"),
    NORMAL("normal", "settings_db_level_normal"),
    STRICT("strict", "settings_db_level_strict"),
    SQLCIPHER("sqlcipher", "settings_db_level_sqlcipher", supported = false);

    companion object {
        fun fromId(id: String?): DbEncryptionLevel = values().firstOrNull { it.id == id } ?: NORMAL
    }
}

/** 密钥文件里的封装格式 → 实际档位（不能只信偏好，否则会对用户谎报「已绑定本机」）。 */
fun detectWrappedLevel(text: String?): DbEncryptionLevel? = when {
    text == null -> null
    text.contains(":mk:v1:") -> DbEncryptionLevel.NORMAL
    text.contains(":dpapi:v1:") -> DbEncryptionLevel.STRICT
    else -> null
}
