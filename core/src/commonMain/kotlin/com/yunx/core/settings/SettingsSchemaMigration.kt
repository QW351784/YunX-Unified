// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 设置 schema 版本迁移
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: docs/公共接口契约与工程结构.md §1.3 (键名冻结表)
// references/YunX-Desktop/.../SettingsRepository.kt (proxy_enabled / 单位 / 常量)
// references/yunx_flutter/lib/data/settings/app_settings.dart (snake_case 键)
package com.yunx.core.settings

import com.yunx.core.storage.KeyValueStorage

/** 迁移结果：写入的键数、被丢弃的旧键数、版本号变化，供诊断日志与测试 fixture 断言。 */
data class SchemaMigrationReport(
    val fromVersion: Int,
    val toVersion: Int,
    val writtenKeys: Int,
    val removedLegacyKeys: Int,
    val convertedUnits: Int,
)

/**
 * 把三端旧偏好统一成契约键名（camelCase）并归一化单位。
 *
 * v0→v1: snake_case 别名映射（Android SharedPreferences / Flutter settings 表 / Windows .properties）
 * v1→v2: 旧语义键转换（proxy_enabled、字节单位 → KB、ms → 秒、dark_mode → themeMode 等）
 * v2→v3: 平台线程映射合并、GitHub 镜像模式拆分、C2 依赖 C1 收敛
 *
 * 幂等：已处于目标版本时不做任何写；失败由调用方保守重试（不删旧键直到新键写成功）。
 */
object SettingsSchemaMigration {
    const val VERSION_KEY = SettingsKeys.SETTINGS_SCHEMA_VERSION

    /** snake_case / 旧键 → 契约键。未列出的键保持原样由 normalize 处理。 */
    val ALIASES: Map<String, String> = mapOf(
        "cloud_thumbnails" to SettingsKeys.CLOUD_THUMBNAILS,
        "file_name_multi_line" to SettingsKeys.FILE_NAME_MULTI_LINE,
        "hide_unlogged_drives" to SettingsKeys.HIDE_UNLOGGED_DRIVES,
        "drive_order" to SettingsKeys.DRIVE_ORDER,
        "open_folder_after_download" to SettingsKeys.OPEN_FOLDER_AFTER_DOWNLOAD,
        "download_engine" to SettingsKeys.DOWNLOAD_ENGINE,
        "download_threads" to SettingsKeys.DOWNLOAD_THREADS,
        "max_concurrent_downloads" to SettingsKeys.MAX_CONCURRENT_DOWNLOADS,
        "download_speed_limit" to "download_speed_limit@legacy", // v1 临时键，v2 换算为 speedLimitKbps
        "download_dir_uri" to SettingsKeys.DOWNLOAD_DIR,
        "download_directory_uri" to SettingsKeys.DOWNLOAD_DIR,
        "download_retry_count" to "download_retry_count@legacy",
        "multi_account_download" to SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED,
        "multi_source_download" to SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED,
        "http2_enabled" to SettingsKeys.HTTP2_ENABLED,
        "download_buffer_size" to "download_buffer_size@legacy",
        "slow_preempt_enabled" to SettingsKeys.SLOW_PREEMPT_ENABLED,
        "slow_preempt_min_bps" to "slow_preempt_min_bps@legacy",
        "slow_preempt_min_age_ms" to "slow_preempt_min_age_ms@legacy",
        "direct_write_single_thread" to SettingsKeys.SINGLE_THREAD_DIRECT_WRITE,
        "direct_write_multi_thread" to SettingsKeys.MULTI_THREAD_DIRECT_WRITE,
        "home_shortcut_enabled" to SettingsKeys.HOME_SHORTCUTS_ENABLED,
        "keep_download_when_locked" to SettingsKeys.KEEP_DOWNLOAD_WHEN_LOCKED,
        "keep_awake_downloading" to SettingsKeys.KEEP_DOWNLOAD_WHEN_LOCKED,
        "notification_show_speed" to SettingsKeys.NOTIFICATION_SHOW_SPEED,
        "download_full_sha256" to SettingsKeys.FULL_SHA256_ENABLED,
        "download_debug" to SettingsKeys.DOWNLOAD_DEBUG_ENABLED,
        "proxy_mode" to SettingsKeys.PROXY_MODE,
        "proxy_host" to SettingsKeys.PROXY_HOST,
        "proxy_port" to SettingsKeys.PROXY_PORT,
        "github_mirror_prefix" to "github_mirror_prefix@legacy",
        "github_mirror_fastest" to "github_mirror_fastest@legacy",
        "accept_prerelease_update" to SettingsKeys.ACCEPT_PRERELEASE,
        "ignored_version" to SettingsKeys.IGNORED_VERSION,
        "last_update_check" to SettingsKeys.LAST_UPDATE_CHECK,
        "storage_cache_dir" to SettingsKeys.STORAGE_CACHE_DIR,
        "storage_db_dir" to SettingsKeys.STORAGE_DB_DIR,
        "db_encryption_level" to SettingsKeys.DB_ENCRYPTION_LEVEL,
        "ignore_ssl_cert" to SettingsKeys.IGNORE_SSL_CERT,
        "diagnostic_mode" to SettingsKeys.DIAGNOSTIC_MODE_ENABLED,
        "dark_mode" to SettingsKeys.THEME_MODE,
        "theme_color_mode" to SettingsKeys.THEME_COLOR_MODE,
        "theme_seed_color" to SettingsKeys.THEME_SEED_COLOR,
        "app_icon_variant" to SettingsKeys.APP_ICON_VARIANT,
        "clipboard_suggest_enabled" to SettingsKeys.CLIPBOARD_SUGGEST_ENABLED,
        "clipboard_link_detection" to SettingsKeys.CLIPBOARD_SUGGEST_ENABLED,
        "onboarding_shown" to SettingsKeys.ONBOARDING_SHOWN,
        "window_startup_position" to SettingsKeys.WINDOW_POSITION,
        "close_behavior" to SettingsKeys.CLOSE_BEHAVIOR,
        "preview_engine" to SettingsKeys.FFMPEG_PREVIEW_ENGINE,
        "reduce_motion" to SettingsKeys.REDUCE_MOTION,
    )

    /** 平台线程旧键前缀：download_threads_<platform>。 */
    const val PLATFORM_THREAD_PREFIX = "download_threads_"

    fun currentVersion(storage: KeyValueStorage): Int =
        storage.read(VERSION_KEY)?.toIntOrNull()?.coerceAtLeast(0) ?: 0

    /**
     * 原地迁移；只写契约键与临时 @legacy 键，最后统一清理临时键。
     * @return 报告；已是最新版本时 writtenKeys=0。
     */
    fun migrate(storage: KeyValueStorage): SchemaMigrationReport {
        val from = currentVersion(storage)
        var written = 0
        var removed = 0
        var converted = 0
        // ★ 三个步骤都**始终执行且幂等**：旧偏好可能在任意一次启动、任意来源之后才被导入
        //   （例如先迁移 Flutter、再迁移 Windows .properties），若只按版本号跳过就会漏掉后导入的旧键。
        // v1：snake_case 别名 → 契约键 / 临时 @legacy 键
        val before = storage.snapshot()
        before.forEach { (key, value) ->
            val target = ALIASES[key]
            if (target != null && target != key && storage.read(target) == null) {
                storage.write(target, SettingsSchema.normalize(target.removeSuffix("@legacy"), value))
                written++
            }
        }
        // v2：旧语义键与单位换算
        val legacyBool = storage.read("proxy_enabled")
        if (legacyBool != null && storage.read(SettingsKeys.PROXY_MODE) == null) {
            storage.write(SettingsKeys.PROXY_MODE, if (legacyBool == "true") "manual" else "direct")
            written++
        }
        converted += convertUnits(storage)
        mapOf(
            "accept_prerelease" to SettingsKeys.ACCEPT_PRERELEASE,
            "force_update_version" to SettingsKeys.FORCE_VERSION,
            "update_notes" to SettingsKeys.UPDATE_NOTES,
            "download_detailed_naming" to SettingsKeys.DETAILED_FILE_NAMING,
            "batch_download_new_folder" to SettingsKeys.BATCH_DOWNLOAD_NEW_FOLDER,
        ).forEach { (old, key) ->
            storage.read(old)?.let { if (storage.read(key) == null) { storage.write(key, it); written++ } }
        }
        // v3：平台线程映射合并、镜像模式拆分、C2 依赖 C1
        val platformMap = LinkedHashMap<String, Int>()
        storage.keys().filter { it.startsWith(PLATFORM_THREAD_PREFIX) }.sorted().forEach { key ->
            val platform = key.removePrefix(PLATFORM_THREAD_PREFIX)
            val value = storage.read(key)?.toIntOrNull()?.coerceIn(1, SettingsSchema.MAX_DOWNLOAD_THREADS)
            if (platform.isNotEmpty() && value != null && platform != SettingsSchema.FIXED_THREAD_PLATFORM) {
                platformMap[platform] = value
            }
        }
        if (platformMap.isNotEmpty() && storage.read(SettingsKeys.PLATFORM_DOWNLOAD_THREADS).isNullOrEmpty()) {
            storage.write(SettingsKeys.PLATFORM_DOWNLOAD_THREADS, SettingsSchema.normalizeMap(platformMap.entries.joinToString(",") { "${it.key}=${it.value}" }))
            written++
        }
        val fixed = storage.read("github_mirror_prefix@legacy")
        val fastest = storage.read("github_mirror_fastest@legacy")
        val mirrorMode = storage.read(SettingsKeys.GITHUB_MIRROR_MODE)
        if (!fixed.isNullOrBlank() && (mirrorMode.isNullOrEmpty() || mirrorMode == "auto")) {
            storage.write(SettingsKeys.GITHUB_MIRROR_MODE, "fixed")
            storage.write(SettingsKeys.GITHUB_MIRROR_FIXED, fixed)
            written += 2
        } else if (!fastest.isNullOrBlank() && storage.read(SettingsKeys.GITHUB_MIRROR_FIXED).isNullOrEmpty()) {
            storage.write(SettingsKeys.GITHUB_MIRROR_FIXED, fastest)
            written++
        }
        if (storage.read(SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED) != "true" &&
            storage.read(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED) == "true"
        ) {
            storage.write(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED, "false")
            written++
        }
        if (from < SettingsKeys.CURRENT_SCHEMA_VERSION) storage.write(VERSION_KEY, SettingsKeys.CURRENT_SCHEMA_VERSION.toString())
        // 清理：临时键 + 已映射旧键 + 已合并的平台线程键
        val obsolete = storage.keys().filter { key ->
            key.endsWith("@legacy") ||
                (ALIASES.containsKey(key) && ALIASES[key] != key) ||
                (key.startsWith(PLATFORM_THREAD_PREFIX) && currentVersion(storage) >= 3) ||
                key == "proxy_enabled"
        }
        obsolete.forEach { storage.remove(it); removed++ }
        return SchemaMigrationReport(from, SettingsKeys.CURRENT_SCHEMA_VERSION, written, removed, converted)
    }

    /** 单位换算：字节/秒→KB/s、字节→KB、毫秒→秒。 */
    private fun convertUnits(storage: KeyValueStorage): Int {
        var n = 0
        fun take(legacy: String, target: String, transform: (Long) -> Long) {
            val raw = storage.read(legacy)?.toLongOrNull() ?: return
            if (storage.read(target) != null) return
            val value = transform(raw)
            storage.write(target, SettingsSchema.normalize(target, value.toString()))
            n++
        }
        take("download_speed_limit@legacy", SettingsKeys.SPEED_LIMIT_KBPS) { it / 1024 }
        take("download_buffer_size@legacy", SettingsKeys.READ_BUFFER_KB) { it / 1024 }
        take("slow_preempt_min_bps@legacy", SettingsKeys.SLOW_THRESHOLD_KBPS) { it / 1024 }
        take("slow_preempt_min_age_ms@legacy", SettingsKeys.SLOW_DURATION_SEC) { it / 1000 }
        // 旧值与全局线程数/并发数一致时的 Gopeed 并发同步
        storage.read(SettingsKeys.MAX_CONCURRENT_DOWNLOADS)?.let {
            if (storage.read(SettingsKeys.GOPEED_MAX_RUNNING) == null) {
                storage.write(SettingsKeys.GOPEED_MAX_RUNNING, SettingsSchema.normalize(SettingsKeys.GOPEED_MAX_RUNNING, it))
                n++
            }
        }
        return n
    }

    /** 校验：统一 schema 的所有键在迁移后都能被 normalize 且分组/平台合法。 */
    fun integrityCheck(store: SettingsStore): List<String> {
        val issues = mutableListOf<String>()
        SettingsSchema.specs.forEach { spec ->
            val value = store.get(spec.key)
            SettingsSchema.validate(spec.key, value)?.let { issues.add("${spec.key}: $it") }
            if (spec.group !in SettingGroup.values()) issues.add("${spec.key}: 非法分组")
        }
        return issues
    }
}
