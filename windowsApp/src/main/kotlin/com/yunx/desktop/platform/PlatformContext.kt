// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 来源：references/YunX-Desktop AppContext.kt（04bdd5c）——AI-2 移植适配版。
// 差异：旧三端数据迁移（.yunx-pc 改名 / 便携版搬迁 / 迁移残留清理）归 AI-5 StorageMigrator，
//       本文件只保留目录解析与创建；合并时由 AI-5 在 PlatformContext.init() 之前执行迁移。
package com.yunx.desktop.platform

import java.io.File
import java.util.prefs.Preferences

/**
 * 桌面应用上下文门面（统一工程版）：替代 Android Context。
 * 数据/缓存/临时目录、以及非设置类的杂项偏好（GitHub Token 密文、镜像测速缓存、ffmpeg 已提醒标记等）。
 *
 * 目录分三层（后两层可在「设置 → 储存目录」里改，改完需重启生效）：
 * 1. [dataDir] 数据根目录：默认 `<用户目录>/.yunx-desktop`，可用环境变量 `YUNX_DESKTOP_DATA_DIR` 覆盖；
 *    日志（[filesDir]）与诊断日志目录跟随它，**不可在应用内更改**。
 * 2. [dbDir] 数据库目录：默认＝[dataDir]，放 `yunx.db` 与 `credential.key`（两者必须同处一地）。
 * 3. [cacheDir] 缓存根目录：默认＝`<dataDir>/cache`，放下载分片、合并临时文件、JCEF 浏览器数据。
 *
 * ★ 目录配置键与公共契约一致（storageDbDir / storageCacheDir），启动早期经
 *   [com.yunx.desktop.platform.prefs.SettingsBridge] 读取；合并后由 AI-5 SettingsStore 提供同一份配置。
 * ★ 便携版判定：程序根目录存在 `portable.marker`（见 packaging/windows/portable-package.ps1 / 启动器）。
 * ★ 杂项偏好节点 `yunx/misc`：安装版默认落注册表，AI-5 的 FilePreferencesFactory 会在合并后
 *   把它改存 `<dataDir>/prefs` 本地文件（含旧注册表迁移），本文件不重复实现。
 */
object PlatformContext {

    /** 应用根目录（便携版 = exe 所在目录；开发运行 = 工程目录） */
    val appRootDir: File = resolveAppRoot()

    /** 是否便携版：便携包根目录带 portable.marker（安装包构建会排除它） */
    val isPortable: Boolean = runCatching { File(appRootDir, "portable.marker").isFile }.getOrDefault(false) ||
        System.getProperty("yunx.portable") == "1"

    /** 应用数据根目录：默认 <用户目录>/.yunx-desktop（便携版为 <应用根>/data）；可用环境变量覆盖 */
    val dataDir: File = System.getenv("YUNX_DESKTOP_DATA_DIR")?.let { File(it) }
        ?: if (isPortable) File(appRootDir, "data") else File(System.getProperty("user.home"), ".yunx-desktop")

    /** 杂项偏好（GitHub Token 密文 / 镜像测速缓存 / ffmpeg 已提醒标记等非设置类键） */
    val miscPrefs: Preferences = Preferences.userRoot().node("yunx/misc")

    /** 设置偏好（引导期兜底后端；合并后 AI-5 SettingsStore 接管同一份配置） */
    val settingsPrefs: Preferences = Preferences.userRoot().node("yunx/settings")

    /** 数据库目录（`yunx.db` + `credential.key`）：默认 [dataDir]；lazy 以便合并方先绑定设置后端 */
    val dbDir: File by lazy { resolveConfiguredDir(KEY_DB_DIR, dataDir) }

    /** 缓存根目录（下载分片 / 合并临时文件 / JCEF 浏览器数据）：默认 `<dataDir>/cache` */
    val cacheDir: File by lazy { resolveConfiguredDir(KEY_CACHE_DIR, File(dataDir, "cache")) }

    /** 下载分片目录 */
    val downloadTmpDir: File get() = File(cacheDir, "download_tmp")

    /** 合并暂存目录 */
    val mergeDir: File get() = File(cacheDir, "merge")

    /** 杂项文件目录（日志等）；跟随数据根目录 */
    val filesDir: File get() = File(dataDir, "files")

    /** 契约键名（与 core/api/Settings.kt 的 storage* 一致） */
    internal const val KEY_DB_DIR = "storageDbDir"
    internal const val KEY_CACHE_DIR = "storageCacheDir"

    /** 创建全部目录。旧数据迁移由 AI-5 StorageMigrator 在本方法之前完成。 */
    fun init() {
        listOf(dataDir, dbDir, cacheDir, downloadTmpDir, mergeDir, filesDir).forEach { it.mkdirs() }
    }

    /** 「应用所在目录」预设对应的目标目录：<应用根>/data */
    fun appDataDirPreset(): File = File(appRootDir, "data")

    /** 「应用所在目录」预设对应的缓存目录：<应用根>/data/cache */
    fun appCacheDirPreset(): File = File(appRootDir, "data/cache")

    /** 读取配置的目录；未配置或目录不可用（被删/无权限）时回退默认值，绝不让应用起不来 */
    private fun resolveConfiguredDir(key: String, defaultDir: File): File {
        val raw = com.yunx.desktop.platform.prefs.SettingsBridge.getString(key)?.trim().orEmpty()
        if (raw.isEmpty()) return defaultDir
        val configured = File(raw)
        if (configured.isDirectory) return configured
        if (configured.mkdirs()) return configured
        return defaultDir
    }

    /**
     * 应用根目录：优先取 jpackage 注入的 `jpackage.app-path`，
     * 便携版启动器会把工作目录设为程序根目录（开发运行时为工程目录）。
     */
    private fun resolveAppRoot(): File {
        System.getProperty("jpackage.app-path")?.let { p ->
            File(p).parentFile?.takeIf { it.isDirectory }?.let { return it }
        }
        return File(System.getProperty("user.dir") ?: ".")
    }
}
