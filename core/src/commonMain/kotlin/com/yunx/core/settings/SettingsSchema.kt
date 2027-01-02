// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 统一设置 schema（AI-5 独占 settings 包；api/** 由主 AI 冻结维护）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: docs/公共接口契约与工程结构.md §1.3 (core/api/Settings.kt 键名冻结表)
// references/YunX-Desktop/.../data/prefs/SettingsRepository.kt (常量与范围)
// references/yunx_flutter/lib/data/settings/app_settings.dart (键名与默认值)
// references/YunX/.../data/prefs/SettingsRepository.kt (Android 专属项)
// 契约键名与 docs/公共接口契约与工程结构.md §1.3 完全一致；其他项只通过 SettingsStore 读取。
// 因 docs/YunX-Unified分工说明.md §4.1 把 api/** 划归主 AI，本文件落在 settings 包，详见 CONTRACT_CHANGES.md。
package com.yunx.core.settings

/** 设置值类型。持久化统一为字符串，由 [SettingSpec] 负责编解码与范围校验。 */
enum class SettingType { BOOLEAN, INT, LONG, STRING, ENUM, STRING_LIST, STRING_MAP }

/** 设置分组：两端设置主页与二级页按此分组渲染，语义一致。 */
enum class SettingGroup {
    CLOUD, DOWNLOAD, NETWORK, STORAGE, APPEARANCE, ANDROID, DIAGNOSTICS, GENERAL
}

/** 平台可见性：平台专属项按平台显示，其余两端一致。 */
enum class SettingPlatform { BOTH, ANDROID, WINDOWS }

/** 一条设置的完整规格（键名/类型/默认值/范围/二次确认/平台/分组）。 */
data class SettingSpec(
    val key: String,
    val type: SettingType,
    val default: String,
    val group: SettingGroup,
    val platform: SettingPlatform = SettingPlatform.BOTH,
    val min: Long? = null,
    val max: Long? = null,
    val allowed: List<String> = emptyList(),
    /** 修改前必须弹二次确认（风险项：C1/C2、忽略 SSL、关闭下载调试等）。 */
    val requireConfirmation: Boolean = false,
    /** 重置默认时是否一并清除（缓存型值如 lastUpdateCheck 不参与重置校验）。 */
    val resettable: Boolean = true,
    /** 展示名资源 key（resources/strings_settings.xml 等）。 */
    val labelKey: String = "",
    /** 说明资源 key。 */
    val summaryKey: String = "",
    /** 需要重启才生效（UI 提示）。 */
    val needsRestart: Boolean = false,
    /** 是否含敏感值（不写日志、不进诊断快照）。 */
    val secret: Boolean = false,
)

/** 契约冻结键名；其他 AI 一律使用这里常量，禁止硬编码字符串。 */
object SettingsKeys {
    // 网盘
    const val CLOUD_THUMBNAILS = "cloudThumbnails"
    const val FILE_NAME_MULTI_LINE = "fileNameMultiLine"
    const val HIDE_UNLOGGED_DRIVES = "hideUnloggedDrives"
    const val DRIVE_ORDER = "driveOrder"
    const val OPEN_FOLDER_AFTER_DOWNLOAD = "openFolderAfterDownload"
    // 下载
    const val DOWNLOAD_ENGINE = "downloadEngine"
    const val DOWNLOAD_THREADS = "downloadThreads"
    const val PLATFORM_DOWNLOAD_THREADS = "platformDownloadThreads"
    const val MAX_CONCURRENT_DOWNLOADS = "maxConcurrentDownloads"
    const val SPEED_LIMIT_KBPS = "speedLimitKbps"
    const val DOWNLOAD_DIR = "downloadDir"
    const val GOPEED_MAX_RUNNING = "gopeedMaxRunning"
    const val MULTI_ACCOUNT_DOWNLOAD_ENABLED = "multiAccountDownloadEnabled"
    const val MULTI_SOURCE_DOWNLOAD_ENABLED = "multiSourceDownloadEnabled"
    const val HTTP2_ENABLED = "http2Enabled"
    const val READ_BUFFER_KB = "readBufferKb"
    const val SLOW_PREEMPT_ENABLED = "slowPreemptEnabled"
    const val SLOW_THRESHOLD_KBPS = "slowThresholdKbps"
    const val SLOW_DURATION_SEC = "slowDurationSec"
    const val SINGLE_THREAD_DIRECT_WRITE = "singleThreadDirectWrite"
    const val MULTI_THREAD_DIRECT_WRITE = "multiThreadDirectWrite"
    const val HOME_SHORTCUTS_ENABLED = "homeShortcutsEnabled"
    const val DETAILED_FILE_NAMING = "detailedFileNaming"
    const val BATCH_DOWNLOAD_NEW_FOLDER = "batchDownloadNewFolder"
    const val KEEP_DOWNLOAD_WHEN_LOCKED = "keepDownloadWhenLocked"
    const val NOTIFICATION_SHOW_SPEED = "notificationShowSpeed"
    const val FULL_SHA256_ENABLED = "fullSha256Enabled"
    const val DOWNLOAD_DEBUG_ENABLED = "downloadDebugEnabled"
    // 网络/更新
    const val PROXY_MODE = "proxyMode"
    const val PROXY_HOST = "proxyHost"
    const val PROXY_PORT = "proxyPort"
    const val GITHUB_MIRROR_MODE = "githubMirrorMode"
    const val GITHUB_MIRROR_FIXED = "githubMirrorFixed"
    const val GITHUB_MIRROR_CUSTOM = "githubMirrorCustom"
    const val ACCEPT_PRERELEASE = "acceptPrerelease"
    const val IGNORED_VERSION = "ignoredVersion"
    const val LAST_UPDATE_CHECK = "lastUpdateCheck"
    const val FORCE_VERSION = "forceVersion"
    const val UPDATE_NOTES = "updateNotes"
    // 存储/安全
    const val STORAGE_DOWNLOAD_DIR = "storageDownloadDir"
    const val STORAGE_CACHE_DIR = "storageCacheDir"
    const val STORAGE_DB_DIR = "storageDbDir"
    const val DB_ENCRYPTION_LEVEL = "dbEncryptionLevel"
    const val AUTH_BACKUP_DIR = "authBackupDir"
    const val IGNORE_SSL_CERT = "ignoreSslCert"
    const val DIAGNOSTIC_MODE_ENABLED = "diagnosticModeEnabled"
    // 界面
    const val LANGUAGE = "language"
    const val THEME_MODE = "themeMode"
    const val THEME_COLOR_MODE = "themeColorMode"
    const val THEME_SEED_COLOR = "themeSeedColor"
    const val DYNAMIC_COLOR_ENABLED = "dynamicColorEnabled"
    const val APP_ICON_VARIANT = "appIconVariant"
    const val CLIPBOARD_SUGGEST_ENABLED = "clipboardSuggestEnabled"
    const val ONBOARDING_SHOWN = "onboardingShown"
    const val WINDOW_POSITION = "windowPosition"
    const val CLOSE_BEHAVIOR = "closeBehavior"
    const val RENDER_BACKEND = "renderBackend"
    const val FFMPEG_PREVIEW_ENGINE = "ffmpegPreviewEngine"
    const val FFMPEG_ENGINE_KEY = "ffmpegEngineKey"
    const val REDUCE_MOTION = "reduceMotion"
    // Android 专属
    const val QUICK_SETTINGS_TILE_ENABLED = "quickSettingsTileEnabled"
    const val FLOAT_RESOLVE_ENABLED = "floatResolveEnabled"
    const val DEEP_LINK_ENABLED = "deepLinkEnabled"
    const val SAF_DOWNLOAD_DIR = "safDownloadDir"
    const val PERMISSION_GUIDED = "permissionGuided"
    const val BATTERY_OPTIMIZATION_IGNORED = "batteryOptimizationIgnored"
    const val APK_INSTALL_COMPAT = "apkInstallCompat"
    const val MEDIA_STORE_SAVE_ENABLED = "mediaStoreSaveEnabled"
    // 通用状态（公告 / 支持 / 引导 / schema 版本）
    const val ANNOUNCEMENT_LAST_SEEN_ID = "announcementLastSeenId"
    const val SUPPORT_QR_SAVED = "supportQrSaved"
    const val SETTINGS_SCHEMA_VERSION = "settingsSchemaVersion"

    /** schema 当前版本，见 settings/SettingsSchemaMigration.kt。 */
    const val CURRENT_SCHEMA_VERSION = 3
}

/** 全部设置的唯一真源：schema 校验、默认值、范围、二次确认、重置、平台过滤。 */
object SettingsSchema {
    const val MAX_DOWNLOAD_THREADS = 512
    const val DEFAULT_DOWNLOAD_THREADS = 32
    const val XUNLEI_DOWNLOAD_THREADS = 8
    const val DEFAULT_SEED_COLOR = 0xFF415F91L

    /** 迅雷线程数固定 8，不可修改（与桌面版 DownloadPlatform.XUNLEI 一致）。 */
    const val FIXED_THREAD_PLATFORM = "xunlei"

    val specs: List<SettingSpec> = buildList {
        // ---- 网盘 ----
        add(bool(SettingsKeys.CLOUD_THUMBNAILS, true, SettingGroup.CLOUD, "settings_thumbnails", "settings_thumbnails_desc_on"))
        add(bool(SettingsKeys.FILE_NAME_MULTI_LINE, false, SettingGroup.CLOUD, "settings_file_name_multi_line"))
        add(bool(SettingsKeys.HIDE_UNLOGGED_DRIVES, false, SettingGroup.CLOUD, "settings_hide_unlogged_drives"))
        add(str(SettingsKeys.DRIVE_ORDER, SettingType.STRING_LIST, "", SettingGroup.CLOUD, "settings_drive_order"))
        add(bool(SettingsKeys.OPEN_FOLDER_AFTER_DOWNLOAD, false, SettingGroup.CLOUD, "settings_open_folder_after_download"))
        // ---- 下载 ----
        add(enumSpec(SettingsKeys.DOWNLOAD_ENGINE, "builtin", listOf("builtin", "gopeed"), SettingGroup.DOWNLOAD, "settings_download_engine"))
        add(int(SettingsKeys.DOWNLOAD_THREADS, 32, 1, 512, SettingGroup.DOWNLOAD, "settings_download_threads"))
        add(str(SettingsKeys.PLATFORM_DOWNLOAD_THREADS, SettingType.STRING_MAP, "", SettingGroup.DOWNLOAD, "settings_platform_download_threads"))
        add(int(SettingsKeys.MAX_CONCURRENT_DOWNLOADS, 3, 1, 10, SettingGroup.DOWNLOAD, "settings_max_tasks"))
        add(long(SettingsKeys.SPEED_LIMIT_KBPS, 0, 0, 1_048_576, SettingGroup.DOWNLOAD, "settings_speed_limit"))
        add(str(SettingsKeys.DOWNLOAD_DIR, SettingType.STRING, "", SettingGroup.DOWNLOAD, "settings_download_dir"))
        add(int(SettingsKeys.GOPEED_MAX_RUNNING, 3, 1, 10, SettingGroup.DOWNLOAD, "settings_gopeed_max_running"))
        add(bool(SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED, false, SettingGroup.DOWNLOAD, "settings_multi_account_download", confirm = true))
        add(bool(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED, false, SettingGroup.DOWNLOAD, "settings_multi_source_download", confirm = true))
        add(bool(SettingsKeys.HTTP2_ENABLED, false, SettingGroup.DOWNLOAD, "settings_http2"))
        add(int(SettingsKeys.READ_BUFFER_KB, 64, 16, 4096, SettingGroup.DOWNLOAD, "settings_read_buffer"))
        add(bool(SettingsKeys.SLOW_PREEMPT_ENABLED, true, SettingGroup.DOWNLOAD, "settings_slow_preempt"))
        add(long(SettingsKeys.SLOW_THRESHOLD_KBPS, 12, 4, 10240, SettingGroup.DOWNLOAD, "settings_slow_threshold"))
        add(int(SettingsKeys.SLOW_DURATION_SEC, 15, 5, 600, SettingGroup.DOWNLOAD, "settings_slow_duration"))
        add(bool(SettingsKeys.SINGLE_THREAD_DIRECT_WRITE, false, SettingGroup.DOWNLOAD, "settings_direct_write_single"))
        add(bool(SettingsKeys.MULTI_THREAD_DIRECT_WRITE, false, SettingGroup.DOWNLOAD, "settings_direct_write_multi"))
        add(bool(SettingsKeys.HOME_SHORTCUTS_ENABLED, false, SettingGroup.DOWNLOAD, "settings_home_shortcuts"))
        add(bool(SettingsKeys.DETAILED_FILE_NAMING, false, SettingGroup.DOWNLOAD, "settings_detailed_file_naming"))
        add(bool(SettingsKeys.BATCH_DOWNLOAD_NEW_FOLDER, false, SettingGroup.DOWNLOAD, "settings_batch_download_new_folder"))
        add(bool(SettingsKeys.KEEP_DOWNLOAD_WHEN_LOCKED, true, SettingGroup.DOWNLOAD, "settings_keep_downloading", platform = SettingPlatform.ANDROID))
        add(bool(SettingsKeys.NOTIFICATION_SHOW_SPEED, true, SettingGroup.DOWNLOAD, "settings_notification_progress", platform = SettingPlatform.ANDROID))
        add(bool(SettingsKeys.FULL_SHA256_ENABLED, false, SettingGroup.DOWNLOAD, "settings_full_sha256"))
        add(bool(SettingsKeys.DOWNLOAD_DEBUG_ENABLED, false, SettingGroup.DOWNLOAD, "settings_download_debug", confirm = true))
        // ---- 网络/更新 ----
        add(enumSpec(SettingsKeys.PROXY_MODE, "direct", listOf("direct", "system", "manual"), SettingGroup.NETWORK, "settings_proxy"))
        add(str(SettingsKeys.PROXY_HOST, SettingType.STRING, "", SettingGroup.NETWORK, "settings_proxy_host"))
        add(int(SettingsKeys.PROXY_PORT, 7890, 1, 65535, SettingGroup.NETWORK, "settings_proxy_port"))
        add(enumSpec(SettingsKeys.GITHUB_MIRROR_MODE, "auto", listOf("auto", "fixed", "custom"), SettingGroup.NETWORK, "settings_github_mirror"))
        add(str(SettingsKeys.GITHUB_MIRROR_FIXED, SettingType.STRING, "", SettingGroup.NETWORK, "settings_github_mirror_fixed"))
        add(str(SettingsKeys.GITHUB_MIRROR_CUSTOM, SettingType.STRING, "", SettingGroup.NETWORK, "settings_github_mirror_custom"))
        add(bool(SettingsKeys.ACCEPT_PRERELEASE, false, SettingGroup.NETWORK, "settings_accept_prerelease"))
        add(str(SettingsKeys.IGNORED_VERSION, SettingType.STRING, "", SettingGroup.NETWORK, "settings_ignored_version"))
        add(long(SettingsKeys.LAST_UPDATE_CHECK, 0, 0, Long.MAX_VALUE, SettingGroup.NETWORK, "settings_last_update_check", resettable = false))
        add(str(SettingsKeys.FORCE_VERSION, SettingType.STRING, "", SettingGroup.NETWORK, "settings_force_version"))
        add(str(SettingsKeys.UPDATE_NOTES, SettingType.STRING, "", SettingGroup.NETWORK, "settings_update_notes"))
        // ---- 存储/安全 ----
        add(str(SettingsKeys.STORAGE_DOWNLOAD_DIR, SettingType.STRING, "", SettingGroup.STORAGE, "settings_storage_download_dir", needsRestart = true))
        add(str(SettingsKeys.STORAGE_CACHE_DIR, SettingType.STRING, "", SettingGroup.STORAGE, "settings_storage_cache_dir", needsRestart = true))
        add(str(SettingsKeys.STORAGE_DB_DIR, SettingType.STRING, "", SettingGroup.STORAGE, "settings_storage_db_dir", needsRestart = true))
        add(enumSpec(SettingsKeys.DB_ENCRYPTION_LEVEL, "normal", listOf("loose", "normal", "strict"), SettingGroup.STORAGE, "settings_db_encryption_level"))
        add(str(SettingsKeys.AUTH_BACKUP_DIR, SettingType.STRING, "", SettingGroup.STORAGE, "settings_auth_backup_dir"))
        add(bool(SettingsKeys.IGNORE_SSL_CERT, false, SettingGroup.STORAGE, "settings_ignore_ssl_cert", confirm = true))
        add(bool(SettingsKeys.DIAGNOSTIC_MODE_ENABLED, false, SettingGroup.DIAGNOSTICS, "settings_diagnostic_mode"))
        // ---- 界面 ----
        add(enumSpec(SettingsKeys.LANGUAGE, "zh-Hans", listOf("zh-Hans", "zh-Hant", "en", "ja", "fr"), SettingGroup.APPEARANCE, "settings_language"))
        add(int(SettingsKeys.THEME_MODE, 0, 0, 2, SettingGroup.APPEARANCE, "settings_theme_mode"))
        add(int(SettingsKeys.THEME_COLOR_MODE, 0, 0, 2, SettingGroup.APPEARANCE, "settings_theme_color_mode"))
        add(long(SettingsKeys.THEME_SEED_COLOR, DEFAULT_SEED_COLOR, 0, 0xFFFFFFFF, SettingGroup.APPEARANCE, "settings_theme_seed_color"))
        add(bool(SettingsKeys.DYNAMIC_COLOR_ENABLED, false, SettingGroup.APPEARANCE, "theme_color_dynamic_switch", platform = SettingPlatform.ANDROID))
        add(int(SettingsKeys.APP_ICON_VARIANT, 0, 0, 1, SettingGroup.APPEARANCE, "settings_app_icon_variant"))
        add(bool(SettingsKeys.CLIPBOARD_SUGGEST_ENABLED, true, SettingGroup.APPEARANCE, "settings_clipboard_detect"))
        add(bool(SettingsKeys.ONBOARDING_SHOWN, false, SettingGroup.GENERAL, "settings_onboarding_shown", resettable = false))
        add(enumSpec(SettingsKeys.WINDOW_POSITION, "last", listOf("last", "topLeft", "bottomLeft", "center", "topRight", "bottomRight", "custom"), SettingGroup.APPEARANCE, "settings_window_position", platform = SettingPlatform.WINDOWS, needsRestart = true))
        add(enumSpec(SettingsKeys.CLOSE_BEHAVIOR, "ask", listOf("ask", "exit", "tray"), SettingGroup.APPEARANCE, "settings_close_behavior", platform = SettingPlatform.WINDOWS))
        add(str(SettingsKeys.RENDER_BACKEND, SettingType.STRING, "auto", SettingGroup.APPEARANCE, "settings_render_backend", platform = SettingPlatform.WINDOWS, needsRestart = true))
        add(enumSpec(SettingsKeys.FFMPEG_PREVIEW_ENGINE, "auto", listOf("auto", "javafx", "ffplay"), SettingGroup.APPEARANCE, "settings_ffmpeg_preview_engine"))
        add(str(SettingsKeys.FFMPEG_ENGINE_KEY, SettingType.STRING, "", SettingGroup.APPEARANCE, "settings_ffmpeg_engine_key", secret = true))
        add(bool(SettingsKeys.REDUCE_MOTION, false, SettingGroup.APPEARANCE, "settings_reduce_motion"))
        // ---- Android 专属 ----
        add(bool(SettingsKeys.QUICK_SETTINGS_TILE_ENABLED, true, SettingGroup.ANDROID, "settings_quick_settings_tile", platform = SettingPlatform.ANDROID))
        add(bool(SettingsKeys.FLOAT_RESOLVE_ENABLED, true, SettingGroup.ANDROID, "settings_float_resolve", platform = SettingPlatform.ANDROID))
        add(bool(SettingsKeys.DEEP_LINK_ENABLED, true, SettingGroup.ANDROID, "settings_deep_link", platform = SettingPlatform.ANDROID))
        add(str(SettingsKeys.SAF_DOWNLOAD_DIR, SettingType.STRING, "", SettingGroup.ANDROID, "settings_saf_download_dir", platform = SettingPlatform.ANDROID))
        add(bool(SettingsKeys.PERMISSION_GUIDED, false, SettingGroup.ANDROID, "settings_permission_guided", platform = SettingPlatform.ANDROID))
        add(bool(SettingsKeys.BATTERY_OPTIMIZATION_IGNORED, false, SettingGroup.ANDROID, "settings_battery_optimization", platform = SettingPlatform.ANDROID))
        add(bool(SettingsKeys.APK_INSTALL_COMPAT, false, SettingGroup.ANDROID, "settings_apk_install_compat", platform = SettingPlatform.ANDROID))
        add(bool(SettingsKeys.MEDIA_STORE_SAVE_ENABLED, true, SettingGroup.ANDROID, "settings_media_store_save", platform = SettingPlatform.ANDROID))
        // ---- 通用状态 ----
        add(str(SettingsKeys.ANNOUNCEMENT_LAST_SEEN_ID, SettingType.STRING, "", SettingGroup.GENERAL, "settings_announcement_last_seen", resettable = false))
        add(bool(SettingsKeys.SUPPORT_QR_SAVED, false, SettingGroup.GENERAL, "settings_support_qr_saved", resettable = false))
        add(int(SettingsKeys.SETTINGS_SCHEMA_VERSION, 3, 0, Int.MAX_VALUE.toLong(), SettingGroup.GENERAL, "settings_schema_version", resettable = false))
    }

    private val byKey: Map<String, SettingSpec> = specs.associateBy { it.key }

    fun spec(key: String): SettingSpec? = byKey[key]
    fun contains(key: String): Boolean = byKey.containsKey(key)
    fun keys(): Set<String> = byKey.keys
    fun defaults(): Map<String, String> = specs.associate { it.key to it.default }
    fun ofGroup(group: SettingGroup, platform: SettingPlatform): List<SettingSpec> =
        specs.filter { it.group == group && (it.platform == SettingPlatform.BOTH || it.platform == platform) }

    /** 归一化：非法/越界/非法枚举一律回落到默认值（手改偏好、迁移脏值都走这里）。 */
    fun normalize(key: String, raw: String?): String {
        val s = byKey[key] ?: return raw ?: ""
        if (raw == null) return s.default
        val value = raw.trim()
        return when (s.type) {
            SettingType.BOOLEAN -> if (value.equals("true", true)) "true" else if (value.equals("false", true)) "false" else s.default
            SettingType.INT, SettingType.LONG -> {
                val n = value.toLongOrNull() ?: return s.default
                n.coerceIn(s.min ?: Long.MIN_VALUE, s.max ?: Long.MAX_VALUE).toString()
            }
            SettingType.ENUM -> if (s.allowed.isEmpty() || value in s.allowed) value else s.default
            SettingType.STRING_LIST -> value.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")
            SettingType.STRING_MAP -> normalizeMap(value)
            SettingType.STRING -> value.take(4096)
        }
    }

    /** "quark=64,uc=16" → 键去重、值按 1..512 收敛，迅雷恒为 8。 */
    fun normalizeMap(value: String): String = value.split(',', '\n')
        .map { it.trim() }.filter { it.isNotEmpty() }
        .mapNotNull { entry ->
            val parts = entry.split('=', limit = 2)
            if (parts.size != 2) return@mapNotNull null
            val k = parts[0].trim()
            val v = parts[1].trim().toLongOrNull()?.coerceIn(1, MAX_DOWNLOAD_THREADS.toLong()) ?: return@mapNotNull null
            if (k.isEmpty()) return@mapNotNull null
            k to if (k == FIXED_THREAD_PLATFORM) XUNLEI_DOWNLOAD_THREADS else v.toInt()
        }.toMap().toList().joinToString(",") { (k, v) -> "$k=$v" }

    /** 校验结果：合法返回 null，非法返回可直接展示的原因。 */
    fun validate(key: String, value: String): String? {
        val s = byKey[key] ?: return "未知设置键：$key"
        return when (s.type) {
            SettingType.BOOLEAN -> if (value == "true" || value == "false") null else "需要布尔值"
            SettingType.INT, SettingType.LONG -> {
                val n = value.toLongOrNull() ?: return "需要数字"
                if (s.min != null && n < s.min) "不得小于 ${s.min}" else if (s.max != null && n > s.max) "不得大于 ${s.max}" else null
            }
            SettingType.ENUM -> if (value in s.allowed) null else "可选值：${s.allowed.joinToString()}"
            SettingType.STRING_LIST, SettingType.STRING_MAP -> null
            SettingType.STRING -> if (value.length <= 4096) null else "长度超过 4096"
        }
    }

    private fun bool(key: String, def: Boolean, group: SettingGroup, label: String, summary: String = "", confirm: Boolean = false, platform: SettingPlatform = SettingPlatform.BOTH, resettable: Boolean = true) =
        SettingSpec(key, SettingType.BOOLEAN, def.toString(), group, platform, requireConfirmation = confirm, labelKey = label, summaryKey = summary, resettable = resettable)
    private fun int(key: String, def: Int, min: Long, max: Long, group: SettingGroup, label: String, platform: SettingPlatform = SettingPlatform.BOTH, resettable: Boolean = true) =
        SettingSpec(key, SettingType.INT, def.toString(), group, platform, min, max, labelKey = label, resettable = resettable)
    private fun long(key: String, def: Long, min: Long, max: Long, group: SettingGroup, label: String, resettable: Boolean = true) =
        SettingSpec(key, SettingType.LONG, def.toString(), group, SettingPlatform.BOTH, min, max, labelKey = label, resettable = resettable)
    private fun str(key: String, type: SettingType, def: String, group: SettingGroup, label: String, platform: SettingPlatform = SettingPlatform.BOTH, needsRestart: Boolean = false, secret: Boolean = false, resettable: Boolean = true) =
        SettingSpec(key, type, def, group, platform, labelKey = label, needsRestart = needsRestart, secret = secret, resettable = resettable)
    private fun enumSpec(key: String, def: String, allowed: List<String>, group: SettingGroup, label: String, platform: SettingPlatform = SettingPlatform.BOTH, needsRestart: Boolean = false) =
        SettingSpec(key, SettingType.ENUM, def, group, platform, allowed = allowed, labelKey = label, needsRestart = needsRestart)
}
