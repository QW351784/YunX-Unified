// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：core/github 的运行时接缝。
// 背景：补充口径规定 AI-2 在 core 的独占目录只有 core/**/github/**，
//       因此 GitHub 共享实现（jvmAndAndroidMain，Android 与桌面共用）不直接依赖
//       windowsApp/platform 的 HttpClients/PlatformLog/SettingsBridge，也不依赖 AI-5 的设置/存储实现，
//       而是经本对象注入；桌面由 DesktopPlatformBindings 绑定，Android 由主 AI（AI-1）绑定。
package com.yunx.core.github

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * GitHub 模块运行时：HTTP 客户端、日志、镜像设置、Token 存储与加密的可注入接缝。
 *
 * 默认值保证模块在未绑定时也能安全工作（公开仓库匿名访问）：
 * - [http]：默认 OkHttpClient（宽松超时，直连）；桌面绑定后沿用应用代理/HTTP2 设置；
 * - [log]：默认 stdout；绑定后走 AI-5 DiagnosticLog（脱敏/轮转由其负责）；
 * - [mirrorSettings]：默认内存实现（auto 模式）；绑定后读公共契约键 githubMirrorMode/Fixed/Custom；
 * - [tokenStorage]/[tokenCipher]：默认内存存储 + 无加密器 —— **未绑定加密器时拒绝写入 Token**，
 *   绝不明文落盘；桌面默认绑定 DPAPI，合并时可改绑 AI-5 FileCredentialCipher 兼容旧三端数据。
 */
object GitHubRuntime {

    /** HTTP 客户端工厂（api：宽松超时；download：大并发分片） */
    interface HttpFactory {
        fun apiClient(): OkHttpClient
        fun downloadClient(): OkHttpClient
    }

    /** 日志槽（level: I/D/W/E）；绑定后由 AI-5 DiagnosticLog 统一落盘与脱敏 */
    fun interface LogSink {
        fun write(level: String, tag: String, msg: String)
    }

    /** 镜像设置（键语义与公共契约 githubMirror* 一致） */
    interface MirrorSettings {
        /** 固定使用的镜像前缀（fixed/custom 模式）；null/空 = auto（实测选最快） */
        var githubMirrorPrefix: String?

        /** 最近一次测速的最快前缀（缓存） */
        var githubMirrorFastest: String?

        /** 最近一次测速完成时间戳（毫秒）；0 = 从未测过 */
        var githubMirrorProbedAt: Long
    }

    /** Token 密文存储（桌面 java.util.prefs / Android SharedPreferences，由绑定方提供） */
    interface TokenStorage {
        fun get(key: String): String?
        fun put(key: String, value: String)
        fun remove(key: String)
    }

    /** Token 加解密（与 AI-5 CredentialCipher 同形，便于合并时一行适配） */
    interface TokenCipher {
        fun encrypt(plaintext: String, purpose: String): String
        fun decrypt(stored: String, purpose: String): String
        fun isEncrypted(stored: String): Boolean
    }

    @Volatile
    var http: HttpFactory = DefaultHttpFactory

    @Volatile
    var log: LogSink = LogSink { level, tag, msg -> println("$level/$tag: $msg") }

    @Volatile
    var mirrorSettings: MirrorSettings = InMemoryMirrorSettings

    @Volatile
    var tokenStorage: TokenStorage = InMemoryTokenStorage

    /** null = 未绑定加密器：GitHubTokenStore 拒绝写入、读取按未配置处理 */
    @Volatile
    var tokenCipher: TokenCipher? = null

    fun apiClient(): OkHttpClient = http.apiClient()
    fun downloadClient(): OkHttpClient = http.downloadClient()

    private object DefaultHttpFactory : HttpFactory {
        private val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(120, TimeUnit.SECONDS)
                .build()
        }

        override fun apiClient(): OkHttpClient = client
        override fun downloadClient(): OkHttpClient = client
    }

    private object InMemoryMirrorSettings : MirrorSettings {
        override var githubMirrorPrefix: String? = null
        override var githubMirrorFastest: String? = null
        override var githubMirrorProbedAt: Long = 0L
    }

    private object InMemoryTokenStorage : TokenStorage {
        private val map = HashMap<String, String>()

        @Synchronized
        override fun get(key: String): String? = map[key]

        @Synchronized
        override fun put(key: String, value: String) {
            map[key] = value
        }

        @Synchronized
        override fun remove(key: String) {
            map.remove(key)
        }
    }
}

/**
 * 包内日志门面：与 android.util.Log 同签名，移植代码无需改调用点。
 * 仅包内可见，避免与平台日志门面混淆；实际输出经 [GitHubRuntime.log] 注入。
 */
internal object Log {
    fun i(tag: String, msg: String) = GitHubRuntime.log.write("I", tag, msg)
    fun d(tag: String, msg: String) = GitHubRuntime.log.write("D", tag, msg)
    fun w(tag: String, msg: String) = GitHubRuntime.log.write("W", tag, msg)
    fun e(tag: String, msg: String) = GitHubRuntime.log.write("E", tag, msg)
}
