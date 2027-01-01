// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：Windows DPAPI Token 加密器（GitHub Token 默认加密后端）。
// 合并说明：MainAgent 可改绑 AI-5 FileCredentialCipher（AES-GCM，credential.key），
//           以兼容旧 YunX-Desktop 已保存的 "yunx:v1:..." 格式 Token；
//           本实现输出 "yunx:dpapi:v1:..."，两者前缀不同、互不混淆。
package com.yunx.desktop.platform.crypto

import com.sun.jna.platform.win32.Crypt32Util
import com.yunx.core.github.GitHubRuntime
import java.util.Base64

/**
 * 用 Windows DPAPI（当前用户作用域）加密 GitHub Token：
 * - 密钥由 Windows 管理，不可导出，换机器/换用户自然解不开；
 * - purpose 作为熵（entropy）参与加解密，不同用途的密文不能互相解；
 * - 严禁把明文/密文写日志（调用方 GitHubTokenStore 已保证）。
 *
 * 非 Windows 平台：encrypt/decrypt 抛 [UnsupportedOperationException]，
 * GitHubTokenStore 按「未配置/写入失败」处理，绝不明文落盘。
 */
class DpapiTokenCipher : GitHubRuntime.TokenCipher {

    override fun encrypt(plaintext: String, purpose: String): String {
        requireWindows()
        val protected = Crypt32Util.cryptProtectData(
            plaintext.toByteArray(Charsets.UTF_8),
            purpose.toByteArray(Charsets.UTF_8),
            CRYPTPROTECT_UI_FORBIDDEN,
            null,
            null
        )
        return PREFIX + Base64.getEncoder().encodeToString(protected)
    }

    override fun decrypt(stored: String, purpose: String): String {
        requireWindows()
        require(stored.startsWith(PREFIX)) { "不是 DPAPI 格式的密文" }
        val bytes = Base64.getDecoder().decode(stored.removePrefix(PREFIX))
        val plain = Crypt32Util.cryptUnprotectData(
            bytes,
            purpose.toByteArray(Charsets.UTF_8),
            CRYPTPROTECT_UI_FORBIDDEN,
            null
        )
        return String(plain, Charsets.UTF_8)
    }

    override fun isEncrypted(stored: String): Boolean = stored.startsWith(PREFIX)

    private fun requireWindows() {
        check(System.getProperty("os.name").orEmpty().lowercase().contains("windows")) {
            "DPAPI 仅在 Windows 可用"
        }
    }

    companion object {
        private const val PREFIX = "yunx:dpapi:v1:"
        private const val CRYPTPROTECT_UI_FORBIDDEN = 0x01
    }
}
