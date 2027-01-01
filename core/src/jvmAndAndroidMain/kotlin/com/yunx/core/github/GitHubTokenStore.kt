// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 移植自 references/YunX-Desktop@04bdd5c（AGPL-3.0，上游版权保留）——AI-2 统一工程适配。
package com.yunx.core.github


/**
 * GitHub Token 加密存储。
 *
 * 安全说明：
 * - GitHub App 用户 Token 用于读取已授权的仓库；
 * - **严禁明文存储**：统一经 [GitHubRuntime.tokenCipher] 加密（桌面默认 DPAPI，合并时可改绑 AI-5 FileCredentialCipher 以兼容旧数据）后落盘；
 * - **严禁输出到日志**，**严禁在 UI 中回显完整 Token**（输入框用 PasswordVisualTransformation）。
 *
 * 桌面版以 [GitHubRuntime.tokenStorage]（桌面绑定 java.util.prefs，Android 由主 AI 绑定 SharedPreferences）替代 Android SharedPreferences，键名保持语义一致。
 */
object GitHubTokenStore {

    private const val KEY_TOKEN = "github_token_encrypted"
    private const val PURPOSE = "github_token"

    private val cipher: GitHubRuntime.TokenCipher?
        get() = GitHubRuntime.tokenCipher

    /** 读取已加密 Token 并解密；未配置、未绑定加密器或**当前解不开**返回 null */
    fun getToken(): String? {
        val c = cipher ?: return null
        val stored = GitHubRuntime.tokenStorage.get(KEY_TOKEN) ?: return null
        return runCatching { c.decrypt(stored, PURPOSE) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        // ★ 解密失败**不要删**（对齐上游 #179「凭证加固」）：密钥一时读不到（文件被占用等）就删掉，
        //   等于把用户配置的 Token 永久丢掉。本次返回 null（界面按「未配置」处理），
        //   下次读取能解开时自动恢复。
    }

    /** 设置/更新 Token；传 null 或空串则清除。返回是否确实写入成功 */
    fun setToken(token: String?): Boolean {
        val prefs = GitHubRuntime.tokenStorage
        val trimmed = token?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            prefs.remove(KEY_TOKEN)
            GitHubResponseCache.clear()
            return true
        }
        val c = cipher
        if (c == null) {
            // 未绑定加密器：绝不明文落盘
            Log.w("YunX-GitHub", "Token 加密器未绑定，拒绝写入")
            return false
        }
        return runCatching {
            prefs.put(KEY_TOKEN, c.encrypt(trimmed, PURPOSE))
            GitHubResponseCache.clear()
            true
        }.getOrElse {
            // 加密失败（密钥暂时不可用）：保留原值，不要覆盖成空
            Log.w("YunX-GitHub", "Token 加密失败，保留原值：${it.message ?: it.javaClass.simpleName}")
            false
        }
    }

    /**
     * 是否「已配置**且当前能读出来**」。
     *
     * ★ 刻意解密一次：密文读不出来时若仍报「已配置」，界面会显示已登录 GitHub，
     *   实际每个请求都在静默走匿名限额（60 次/小时）。调用方应 remember 结果、别每帧调。
     */
    fun hasToken(): Boolean = getToken() != null
}
