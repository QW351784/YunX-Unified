// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 旧三端数据源清单与字段映射
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/yunx_flutter/lib/data/auth/legacy_migrator.dart (_legacySpecs 12 表)
// references/YunX/.../data/db/ *、SettingsRepository.kt、AuthBackupManager.kt
// references/YunX-Desktop/.../data/storage/StorageMigrator.kt、AppContext.kt
package com.yunx.core.storage.migrations

/** 旧账号凭证种类（与 AI-1 的 account/auth 契约一致）。 */
enum class CredentialKind { COOKIE, TOKEN }

/** 老表某一列 → 新凭证字段；[purposeField] 即 Android Keystore AAD (`<平台>.<字段>`)。 */
data class LegacyField(val column: String, val purposeField: String)

/** 一张旧账号表的迁移规格。 */
data class LegacyTableSpec(
    val table: String,
    val platform: String,
    val kind: CredentialKind,
    val fields: List<LegacyField>,
    /** video_account 之类按行带平台名的表。 */
    val platformColumn: String? = null,
)

/** 旧三端来源。 */
enum class LegacyOrigin { ANDROID, FLUTTER, WINDOWS }

/** 一个可迁移来源的路径集合（测试可注入 fixture 目录）。 */
data class LegacySourceSet(
    val origin: LegacyOrigin,
    val databaseDir: String,
    val prefsDir: String,
    val extraDirs: List<String> = emptyList(),
)

object LegacySources {
    /** Android：/data/data/<pkg>/databases/yunx.db、shared_prefs、Keystore `yunx:v1:` AAD。 */
    const val ANDROID_DB = "yunx.db"
    const val ANDROID_PREFS = "shared_prefs/yunx_settings.xml"
    const val ANDROID_CRYPTO_PREFIX = "yunx:v1:"
    const val ANDROID_AUTH_BACKUP = ".yunx"

    /** Flutter：旧 Room/Drift 库、Preference、认证备份 .yunx。 */
    const val FLUTTER_DB = "yunx.db"
    const val FLUTTER_PREFS = "shared_prefs/FlutterSharedPreferences.xml"
    const val FLUTTER_AUTH_BACKUP = ".yunx"

    /** Windows：%USERPROFILE%\.yunx-desktop、便携版 data/、旧注册表 .properties。 */
    const val WINDOWS_HOME_DIR = ".yunx-desktop"
    const val WINDOWS_PORTABLE_DIR = "data"
    const val WINDOWS_PROPERTIES = "yunx-desktop.properties"
    const val WINDOWS_DB = "yunx.db"
    const val WINDOWS_KEY = "credential.key"

    /** 旧注册表 .properties 里的键（与桌面 SettingsRepository 的 java.util.prefs 键一致）。 */
    val WINDOWS_PROPERTY_KEYS = listOf(
        "download_threads", "max_concurrent_downloads", "download_speed_limit", "download_dir_uri",
        "proxy_mode", "proxy_host", "proxy_port", "dark_mode", "theme_color_mode", "theme_seed_color",
        "close_behavior", "diagnostic_mode", "download_debug", "ignore_ssl_cert", "db_encryption_level",
        "github_mirror_prefix", "accept_prerelease_update", "window_startup_position",
    )

    /** 缓存目录里属于本应用的顶层条目：共享位置只搬这些，避免把用户整个盘复制一遍。 */
    val OWNED_CACHE_DIRS = setOf("download_tmp", "merge", "jcef", "jcef-bundle", "logs", "diagnostic_logs")
    val OWNED_CACHE_PREFIXES = listOf("browser-cookies-", "ff-cookies-", "ffmpeg-download-", "jcef.crashed-")
    const val JCEF_RUNNING_MARKER = ".yunx-jcef-running"
    /** 不拷贝、会在新位置自愈的 JCEF 解包产物。 */
    val SELF_HEALING_NAMES = setOf("jcef-bundle")

    fun isOwnedCacheEntry(name: String): Boolean =
        name in OWNED_CACHE_DIRS || name == JCEF_RUNNING_MARKER || OWNED_CACHE_PREFIXES.any { name.startsWith(it) }

    /** Flutter legacy_migrator.dart 的 12 张旧表（一列不漏，含 xunlei.authType / c139.authorization）。 */
    val TABLE_SPECS: List<LegacyTableSpec> = listOf(
        spec("quark_account", "quark", CredentialKind.COOKIE, "cookie"),
        spec("uc_account", "uc", CredentialKind.COOKIE, "cookie"),
        spec("baidu_account", "baidu", CredentialKind.COOKIE, "cookie"),
        spec("c139_account", "c139", CredentialKind.COOKIE, "cookie", "authorization"),
        spec("pan115_account", "pan115", CredentialKind.COOKIE, "cookie"),
        spec("lanzou_account", "lanzou", CredentialKind.COOKIE, "cookie"),
        spec("pan123_account", "pan123", CredentialKind.TOKEN, "accessToken", "account"),
        spec("guangya_account", "guangya", CredentialKind.TOKEN, "accessToken", "refreshToken", "deviceId", "deviceSign", "account"),
        spec("ilanzou_account", "ilanzou", CredentialKind.TOKEN, "appToken", "password", "uuid", "account", "userId"),
        spec("xunlei_account", "xunlei", CredentialKind.TOKEN, "accessToken", "refreshToken", "deviceId", "captchaToken", "authType"),
        LegacyTableSpec(
            table = "video_account", platform = "video", kind = CredentialKind.COOKIE,
            fields = listOf(LegacyField("cookie", "video.cookie")), platformColumn = "platform",
        ),
    )

    private fun spec(table: String, platform: String, kind: CredentialKind, vararg columns: String) =
        LegacyTableSpec(table, platform, kind, columns.map { LegacyField(it, "$platform.$it") })
}
