// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：桌面设置接缝。
// 公共契约规定设置 schema 由 AI-5 唯一维护（core/api/Settings.kt + SettingsStore），
// 本对象是 AI-2 桌面代码读取设置的唯一入口：键名与契约一致，后端可注入。
// 合并时由 MainAgent 调 [bind] 把后端换成 AI-5 SettingsStore 的 get/set 适配；
// 绑定前用 java.util.prefs（节点 yunx/settings）兜底，保证桌面冒烟可运行。
package com.yunx.desktop.platform.prefs

import com.yunx.desktop.platform.PlatformContext

/**
 * 桌面设置桥：只暴露 AI-2 代码用到的键，全部使用公共契约键名。
 * 非设置类杂项键（ffmpeg 已提醒标记、浏览器接管弹窗上次目录、镜像测速缓存）
 * 走 [PlatformContext.miscPrefs]，不进设置 schema。
 */
object SettingsBridge {

    /** 键值后端（与 AI-5 SettingsStore.get/set 同形，便于合并时一行适配） */
    interface KeyValueBackend {
        fun getString(key: String): String?
        fun putString(key: String, value: String)
    }

    private object PrefsBackend : KeyValueBackend {
        override fun getString(key: String): String? = PlatformContext.settingsPrefs.get(key, null)
        override fun putString(key: String, value: String) {
            PlatformContext.settingsPrefs.put(key, value)
        }
    }

    @Volatile
    private var backend: KeyValueBackend = PrefsBackend

    /** 合并时绑定 AI-5 SettingsStore（键名不变） */
    fun bind(backend: KeyValueBackend) {
        this.backend = backend
    }

    fun getString(key: String): String? = backend.getString(key)
    fun putString(key: String, value: String) = backend.putString(key, value)

    // ---------- 预览引擎（契约键 ffmpegPreviewEngine） ----------

    const val PREVIEW_AUTO = "auto"
    const val PREVIEW_JAVA_FX = "javafx"
    const val PREVIEW_FFPLAY = "ffplay"

    /** 预览引擎：auto（默认，能拿到 ffplay 就优先）/ javafx / ffplay */
    var previewEngine: String
        get() = when (getString("ffmpegPreviewEngine")) {
            PREVIEW_JAVA_FX -> PREVIEW_JAVA_FX
            PREVIEW_FFPLAY -> PREVIEW_FFPLAY
            else -> PREVIEW_AUTO
        }
        set(value) {
            putString("ffmpegPreviewEngine", when (value) {
                PREVIEW_JAVA_FX -> PREVIEW_JAVA_FX
                PREVIEW_FFPLAY -> PREVIEW_FFPLAY
                else -> PREVIEW_AUTO
            })
        }

    /** 是否已提醒过安装 ffmpeg 引擎（视频预览与 DASH 合轨共用；杂项键，不进设置 schema） */
    var ffmpegEngineAsked: Boolean
        get() = PlatformContext.miscPrefs.getBoolean("ffmpeg_engine_asked", false)
        set(value) {
            PlatformContext.miscPrefs.putBoolean("ffmpeg_engine_asked", value)
        }

    // ---------- 下载（契约键 downloadThreads；平台细分由 AI-4 消费） ----------

    /** 单任务线程数上限（与任务卡一致：最高 512） */
    const val MAX_DOWNLOAD_THREADS = 512

    /** 通用平台默认下载线程数（浏览器接管弹窗用；范围校验 1..512） */
    var downloadThreads: Int
        get() = (getString("downloadThreads")?.toIntOrNull() ?: 32).coerceIn(1, MAX_DOWNLOAD_THREADS)
        set(value) {
            putString("downloadThreads", value.coerceIn(1, MAX_DOWNLOAD_THREADS).toString())
        }

    /** 浏览器接管弹窗上次使用的保存目录（杂项键） */
    var browserHookLastSaveDir: String
        get() = PlatformContext.miscPrefs.get("browser_hook_last_save_dir", "")
        set(value) {
            if (value.isBlank()) PlatformContext.miscPrefs.remove("browser_hook_last_save_dir")
            else PlatformContext.miscPrefs.put("browser_hook_last_save_dir", value)
        }

    // ---------- 剪贴板（契约键 clipboardSuggestEnabled） ----------

    /** 剪贴板分享链接弹窗开关 */
    var clipboardSuggestEnabled: Boolean
        get() = getString("clipboardSuggestEnabled")?.toBooleanStrictOrNull() ?: true
        set(value) {
            putString("clipboardSuggestEnabled", value.toString())
        }

    // ---------- GitHub 镜像（契约键 githubMirrorMode/Fixed/Custom） ----------

    /** 镜像模式：auto（默认）/ fixed / custom */
    val githubMirrorMode: String
        get() = when (getString("githubMirrorMode")) {
            "fixed" -> "fixed"
            "custom" -> "custom"
            else -> "auto"
        }

    /**
     * 固定使用的镜像前缀：fixed → githubMirrorFixed；custom → githubMirrorCustom；
     * auto → null（由 GitHubMirror 实测选最快）。
     */
    val githubMirrorPrefix: String?
        get() = when (githubMirrorMode) {
            "fixed" -> getString("githubMirrorFixed")?.takeIf { it.isNotBlank() }
            "custom" -> getString("githubMirrorCustom")?.takeIf { it.isNotBlank() }
            else -> null
        }

    /** 最近一次测速的最快前缀（缓存，杂项键） */
    var githubMirrorFastest: String?
        get() = PlatformContext.miscPrefs.get("github_mirror_fastest", null)
        set(value) {
            if (value.isNullOrBlank()) PlatformContext.miscPrefs.remove("github_mirror_fastest")
            else PlatformContext.miscPrefs.put("github_mirror_fastest", value)
        }

    /** 最近一次测速完成时间戳（毫秒；缓存，杂项键） */
    var githubMirrorProbedAt: Long
        get() = PlatformContext.miscPrefs.getLong("github_mirror_probed_at", 0L)
        set(value) {
            PlatformContext.miscPrefs.putLong("github_mirror_probed_at", value)
        }

    // ---------- 诊断（契约键 diagnosticModeEnabled） ----------

    var diagnosticModeEnabled: Boolean
        get() = getString("diagnosticModeEnabled")?.toBooleanStrictOrNull() ?: false
        set(value) {
            putString("diagnosticModeEnabled", value.toString())
        }
}
