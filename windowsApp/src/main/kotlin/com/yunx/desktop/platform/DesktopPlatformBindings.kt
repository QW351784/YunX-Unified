// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：桌面平台绑定入口 —— MainAgent 合并后在应用启动早期调用一次。
// 把 AI-2 的各接缝绑到统一工程的公共实现（AI-5 SettingsStore/DiagnosticLog）与桌面平台实现。
package com.yunx.desktop.platform

import com.yunx.core.api.DiagnosticLog
import com.yunx.core.github.GitHubRuntime
import com.yunx.desktop.platform.crypto.DpapiTokenCipher
import com.yunx.desktop.platform.log.PlatformLog
import com.yunx.desktop.platform.net.HttpClients
import com.yunx.desktop.platform.net.SystemProxy
import com.yunx.desktop.platform.prefs.SettingsBridge

/**
 * 启动绑定（顺序敏感）：
 * 1. AI-5 的 StorageMigrator 先完成旧数据迁移（见 AI-5 交付说明）；
 * 2. [bindAll]：日志 → DiagnosticLog；设置 → SettingsStore 适配；GitHub 运行时 → 桌面实现；
 * 3. [PlatformContext.init] 创建目录；
 * 4. [applyNetworkSettings] 按设置装配代理/HTTP2。
 *
 * @param diagnosticLog AI-5 DiagnosticLog 实现；null = 暂用 stdout（冒烟）
 * @param settingsBackend AI-5 SettingsStore 的 get/set 适配；null = 暂用 java.util.prefs（冒烟）
 * @param tokenCipher Token 加密器；null = 默认 DPAPI。
 * @param networkInterceptor AI-5 DiagnosticNetworkInterceptor；null = 不记网络诊断。
 *        **兼容旧 YunX-Desktop 数据时请传 AI-5 FileCredentialCipher 适配**（旧密文为 yunx:v1: 前缀）。
 */
object DesktopPlatformBindings {

    fun bindAll(
        diagnosticLog: DiagnosticLog? = null,
        settingsBackend: SettingsBridge.KeyValueBackend? = null,
        tokenCipher: GitHubRuntime.TokenCipher? = null,
        networkInterceptor: okhttp3.Interceptor? = null
    ) {
        if (diagnosticLog != null) PlatformLog.bind(diagnosticLog)
        if (settingsBackend != null) SettingsBridge.bind(settingsBackend)
        if (networkInterceptor != null) HttpClients.diagnosticInterceptor = networkInterceptor

        // GitHub 共享核心（core/github，Android 与桌面共用）的桌面绑定
        GitHubRuntime.http = object : GitHubRuntime.HttpFactory {
            override fun apiClient() = HttpClients.apiClient()
            override fun downloadClient() = HttpClients.downloadClient()
        }
        GitHubRuntime.log = GitHubRuntime.LogSink { level, tag, msg ->
            when (level) {
                "W" -> PlatformLog.w(tag, msg)
                "E" -> PlatformLog.e(tag, msg)
                "D" -> PlatformLog.d(tag, msg)
                else -> PlatformLog.i(tag, msg)
            }
        }
        GitHubRuntime.mirrorSettings = object : GitHubRuntime.MirrorSettings {
            // 前缀由 mode/fixed/custom 派生（设置页归 AI-5），GitHubMirror 只读不写
            override var githubMirrorPrefix: String?
                get() = SettingsBridge.githubMirrorPrefix
                set(@Suppress("UNUSED_PARAMETER") value) {}
            override var githubMirrorFastest: String?
                get() = SettingsBridge.githubMirrorFastest
                set(value) { SettingsBridge.githubMirrorFastest = value }
            override var githubMirrorProbedAt: Long
                get() = SettingsBridge.githubMirrorProbedAt
                set(value) { SettingsBridge.githubMirrorProbedAt = value }
        }
        GitHubRuntime.tokenStorage = object : GitHubRuntime.TokenStorage {
            override fun get(key: String): String? = PlatformContext.miscPrefs.get(key, null)
            override fun put(key: String, value: String) = PlatformContext.miscPrefs.put(key, value)
            override fun remove(key: String) = PlatformContext.miscPrefs.remove(key)
        }
        GitHubRuntime.tokenCipher = tokenCipher ?: DpapiTokenCipher()
    }

    /**
     * 按公共契约键装配网络：proxyMode(direct/system/manual) + proxyHost/proxyPort + http2Enabled。
     * 设置页（AI-5）改动后重新调用即可生效（HttpClients 内部会重建客户端）。
     */
    fun applyNetworkSettings() {
        when (SettingsBridge.getString("proxyMode")) {
            "manual" -> {
                val host = SettingsBridge.getString("proxyHost")?.takeIf { it.isNotBlank() }
                val port = SettingsBridge.getString("proxyPort")?.toIntOrNull() ?: 0
                HttpClients.setProxy(host, port)
            }
            "system" -> {
                when (val inspect = SystemProxy.inspect()) {
                    is SystemProxy.Inspect.Proxy -> HttpClients.setProxy(inspect.host, inspect.port)
                    else -> HttpClients.setProxy(null, 0)
                }
            }
            else -> HttpClients.setProxy(null, 0)
        }
        HttpClients.setHttp2Enabled(SettingsBridge.getString("http2Enabled")?.toBooleanStrictOrNull() ?: false)
    }
}
