// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 类型化设置门面（供 AI-1/2/3/4 调用）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../data/prefs/SettingsRepository.kt
// references/yunx_flutter/lib/data/settings/app_settings.dart
package com.yunx.core.settings


/**
 * 只读语义 + 稀疏写入：所有值最终都落在 [SettingsStore]，避免各 AI 自建偏好文件。
 * 与上游差异：统一 KB/s、KB、秒 单位；旧值单位换算在 SettingsSchemaMigration 完成。
 */
class SettingsRepository(private val store: SettingsStore) {

    // ---------- 网盘 ----------
    val cloudThumbnails: Boolean get() = store.getBoolean(SettingsKeys.CLOUD_THUMBNAILS)
    val fileNameMultiLine: Boolean get() = store.getBoolean(SettingsKeys.FILE_NAME_MULTI_LINE)
    val hideUnloggedDrives: Boolean get() = store.getBoolean(SettingsKeys.HIDE_UNLOGGED_DRIVES)
    val driveOrder: List<String> get() = splitList(SettingsKeys.DRIVE_ORDER)
    val openFolderAfterDownload: Boolean get() = store.getBoolean(SettingsKeys.OPEN_FOLDER_AFTER_DOWNLOAD)

    // ---------- 下载 ----------
    val downloadEngine: String get() = store.get(SettingsKeys.DOWNLOAD_ENGINE)
    val downloadThreads: Int get() = store.getInt(SettingsKeys.DOWNLOAD_THREADS)
    val maxConcurrentDownloads: Int get() = store.getInt(SettingsKeys.MAX_CONCURRENT_DOWNLOADS)
    val speedLimitKbps: Long get() = store.getLong(SettingsKeys.SPEED_LIMIT_KBPS)
    val downloadDir: String get() = store.get(SettingsKeys.DOWNLOAD_DIR)
    val gopeedMaxRunning: Int get() = store.getInt(SettingsKeys.GOPEED_MAX_RUNNING)
    val http2Enabled: Boolean get() = store.getBoolean(SettingsKeys.HTTP2_ENABLED)
    val readBufferKb: Int get() = store.getInt(SettingsKeys.READ_BUFFER_KB)
    val slowPreemptEnabled: Boolean get() = store.getBoolean(SettingsKeys.SLOW_PREEMPT_ENABLED)
    val slowThresholdKbps: Long get() = store.getLong(SettingsKeys.SLOW_THRESHOLD_KBPS)
    val slowDurationSec: Int get() = store.getInt(SettingsKeys.SLOW_DURATION_SEC)
    val singleThreadDirectWrite: Boolean get() = store.getBoolean(SettingsKeys.SINGLE_THREAD_DIRECT_WRITE)
    val multiThreadDirectWrite: Boolean get() = store.getBoolean(SettingsKeys.MULTI_THREAD_DIRECT_WRITE)
    val homeShortcutsEnabled: Boolean get() = store.getBoolean(SettingsKeys.HOME_SHORTCUTS_ENABLED)
    val detailedFileNaming: Boolean get() = store.getBoolean(SettingsKeys.DETAILED_FILE_NAMING)
    val batchDownloadNewFolder: Boolean get() = store.getBoolean(SettingsKeys.BATCH_DOWNLOAD_NEW_FOLDER)
    val keepDownloadWhenLocked: Boolean get() = store.getBoolean(SettingsKeys.KEEP_DOWNLOAD_WHEN_LOCKED)
    val notificationShowSpeed: Boolean get() = store.getBoolean(SettingsKeys.NOTIFICATION_SHOW_SPEED)
    val fullSha256Enabled: Boolean get() = store.getBoolean(SettingsKeys.FULL_SHA256_ENABLED)
    val downloadDebugEnabled: Boolean get() = store.getBoolean(SettingsKeys.DOWNLOAD_DEBUG_ENABLED)

    /** 按平台的线程数：优先 platformDownloadThreads 映射，回落全局值；迅雷恒 8。 */
    fun downloadThreadsFor(platform: String): Int {
        if (platform == SettingsSchema.FIXED_THREAD_PLATFORM) return SettingsSchema.XUNLEI_DOWNLOAD_THREADS
        val map = parseMap(SettingsKeys.PLATFORM_DOWNLOAD_THREADS)
        return (map[platform] ?: downloadThreads).coerceIn(1, SettingsSchema.MAX_DOWNLOAD_THREADS)
    }

    fun setPlatformDownloadThreads(platform: String, value: Int) {
        if (platform == SettingsSchema.FIXED_THREAD_PLATFORM) return
        val map = parseMap(SettingsKeys.PLATFORM_DOWNLOAD_THREADS).toMutableMap()
        map[platform] = value.coerceIn(1, SettingsSchema.MAX_DOWNLOAD_THREADS)
        store.set(SettingsKeys.PLATFORM_DOWNLOAD_THREADS, map.entries.joinToString(",") { "${it.key}=${it.value}" })
    }

    // C1 / C2
    val multiAccountDownloadEnabled: Boolean get() = store.getBoolean(SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED)
    /** C2 只有 C1 开启时才生效（与桌面版 multiSourceActive 同口径）。 */
    fun multiSourceActive(): Boolean = multiAccountDownloadEnabled && store.getBoolean(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED)

    // ---------- 网络 / 更新 ----------
    val proxyMode: String get() = store.get(SettingsKeys.PROXY_MODE)
    val proxyHost: String get() = store.get(SettingsKeys.PROXY_HOST)
    val proxyPort: Int get() = store.getInt(SettingsKeys.PROXY_PORT)
    val githubMirrorMode: String get() = store.get(SettingsKeys.GITHUB_MIRROR_MODE)
    val githubMirrorFixed: String get() = store.get(SettingsKeys.GITHUB_MIRROR_FIXED)
    val githubMirrorCustom: String get() = store.get(SettingsKeys.GITHUB_MIRROR_CUSTOM)
    val acceptPrerelease: Boolean get() = store.getBoolean(SettingsKeys.ACCEPT_PRERELEASE)
    val ignoredVersion: String get() = store.get(SettingsKeys.IGNORED_VERSION)
    val forceVersion: String get() = store.get(SettingsKeys.FORCE_VERSION)
    val updateNotes: String get() = store.get(SettingsKeys.UPDATE_NOTES)

    // ---------- 存储 / 安全 ----------
    val storageDownloadDir: String get() = store.get(SettingsKeys.STORAGE_DOWNLOAD_DIR)
    val storageCacheDir: String get() = store.get(SettingsKeys.STORAGE_CACHE_DIR)
    val storageDbDir: String get() = store.get(SettingsKeys.STORAGE_DB_DIR)
    val dbEncryptionLevel: String get() = store.get(SettingsKeys.DB_ENCRYPTION_LEVEL)
    val ignoreSslCert: Boolean get() = store.getBoolean(SettingsKeys.IGNORE_SSL_CERT)
    val diagnosticModeEnabled: Boolean get() = store.getBoolean(SettingsKeys.DIAGNOSTIC_MODE_ENABLED)
    val authBackupDir: String get() = store.get(SettingsKeys.AUTH_BACKUP_DIR)

    // ---------- 界面 ----------
    val language: String get() = store.get(SettingsKeys.LANGUAGE)
    val themeMode: Int get() = store.getInt(SettingsKeys.THEME_MODE)
    val themeColorMode: Int get() = store.getInt(SettingsKeys.THEME_COLOR_MODE)
    val themeSeedColor: Long get() = store.getLong(SettingsKeys.THEME_SEED_COLOR)
    val dynamicColorEnabled: Boolean get() = store.getBoolean(SettingsKeys.DYNAMIC_COLOR_ENABLED)
    val appIconVariant: Int get() = store.getInt(SettingsKeys.APP_ICON_VARIANT)
    val clipboardSuggestEnabled: Boolean get() = store.getBoolean(SettingsKeys.CLIPBOARD_SUGGEST_ENABLED)
    val onboardingShown: Boolean get() = store.getBoolean(SettingsKeys.ONBOARDING_SHOWN)
    val windowPosition: String get() = store.get(SettingsKeys.WINDOW_POSITION)
    val closeBehavior: String get() = store.get(SettingsKeys.CLOSE_BEHAVIOR)
    val renderBackend: String get() = store.get(SettingsKeys.RENDER_BACKEND)
    val ffmpegPreviewEngine: String get() = store.get(SettingsKeys.FFMPEG_PREVIEW_ENGINE)
    val reduceMotion: Boolean get() = store.getBoolean(SettingsKeys.REDUCE_MOTION)

    /** 设置自定义种子色时同步把主题色模式切到「自定义」（与 Flutter setThemeSeedColor 一致）。 */
    fun setThemeSeedColor(argb: Long) {
        store.set(SettingsKeys.THEME_SEED_COLOR, argb.toString())
        store.set(SettingsKeys.THEME_COLOR_MODE, "2")
    }

    /** 重置「实验性功能」页全部设置为默认值（对应桌面版 resetExperimentalFeatures）。 */
    fun resetExperimentalFeatures() {
        listOf(
            SettingsKeys.HTTP2_ENABLED, SettingsKeys.READ_BUFFER_KB, SettingsKeys.SLOW_PREEMPT_ENABLED,
            SettingsKeys.SLOW_THRESHOLD_KBPS, SettingsKeys.SLOW_DURATION_SEC,
            SettingsKeys.SINGLE_THREAD_DIRECT_WRITE, SettingsKeys.MULTI_THREAD_DIRECT_WRITE,
            SettingsKeys.HOME_SHORTCUTS_ENABLED, SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED,
            SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED,
        ).forEach { key -> SettingsSchema.spec(key)?.let { store.set(key, it.default) } }
    }

    private fun splitList(key: String): List<String> = store.get(key).split(',').map { it.trim() }.filter { it.isNotEmpty() }
    private fun parseMap(key: String): Map<String, Int> = store.get(key).split(',').mapNotNull { entry ->
        val parts = entry.split('=', limit = 2)
        if (parts.size != 2) null else parts[0].trim() to (parts[1].trim().toIntOrNull() ?: return@mapNotNull null)
    }.toMap()
}
