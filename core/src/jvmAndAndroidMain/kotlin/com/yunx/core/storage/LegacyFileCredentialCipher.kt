// YunX-Unified (云析) · AGPL-3.0-or-later
// 旧桌面端凭证解密兼容：AES-256-GCM（yunx:v1:<iv>:<ct>，AAD=purpose）+ 旧 credential.key 解包。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX-Desktop/desktop/src/main/kotlin/com/yunx/app/data/security/{CredentialCipher,DbKeyStore}.kt
package com.yunx.core.storage

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 只读兼容旧桌面端 `/数据目录/credential.key` 的凭证解密器：
 * - 裸 32 字节（loose）直接作为主密钥；
 * - `yunx:key:mk:v1:<salt>:<iv>:<ct>`（normal）= PBKDF2(机器指纹, salt, 21 万次) 解包；
 * - `yunx:key:dpapi:v1:<blob>`（strict）交由宿主注入的 DPAPI 解包函数；
 * - 密文格式 `yunx:v1:<iv b64>:<ct b64>`，AAD 为字段 purpose。
 * 本类只解密不生成新密钥，解不开返回 null（旧密文保留、账号标失效待重登）。
 */
class LegacyFileCredentialCipher(
    private val keyFileProvider: () -> File,
    private val machineFingerprintProvider: () -> String = ::windowsMachineFingerprint,
    private val dpapiUnwrap: (ByteArray) -> ByteArray? = { null },
) : LegacyCrypto {

    private val key: ByteArray? by lazy { runCatching { loadKey() }.getOrNull() }

    private fun loadKey(): ByteArray? {
        val file = keyFileProvider()
        if (!file.isFile) return null
        val raw = file.readBytes()
        val text = runCatching { String(raw, Charsets.UTF_8) }.getOrNull().orEmpty()
        if (!text.startsWith(KEY_PREFIX)) return raw.takeIf { it.size == 32 }
        return when {
            text.startsWith(KEY_PREFIX + "mk:v1:") -> unwrapMachineKey(text.removePrefix(KEY_PREFIX + "mk:v1:"))
            text.startsWith(KEY_PREFIX + "dpapi:v1:") -> {
                val blob = Base64.getDecoder().decode(text.removePrefix(KEY_PREFIX + "dpapi:v1:").trim())
                dpapiUnwrap(blob)?.takeIf { it.size == 32 }
            }
            else -> null
        }
    }

    private fun unwrapMachineKey(body: String): ByteArray? {
        val parts = body.split(":")
        if (parts.size != 3) return null
        val decoder = Base64.getDecoder()
        val salt = decoder.decode(parts[0])
        val iv = decoder.decode(parts[1])
        val ct = decoder.decode(parts[2])
        val spec = PBEKeySpec(machineFingerprintProvider().toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val wrapKey = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(wrapKey, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(ct).takeIf { it.size == 32 }
    }

    override fun decrypt(purpose: String, stored: String): String? = runCatching {
        if (!stored.startsWith(VALUE_PREFIX)) return stored
        val secret = key ?: return null
        val parts = stored.removePrefix(VALUE_PREFIX).split(":")
        if (parts.size != 2) return null
        val iv = Base64.getDecoder().decode(parts[0])
        val ct = Base64.getDecoder().decode(parts[1])
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()

    /** 新写入用（保持与旧桌面端一致的密文格式，便于双向兼容）。 */
    fun encrypt(purpose: String, plaintext: String): String? {
        val secret = key ?: return null
        return runCatching {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
            val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val b64 = Base64.getEncoder()
            VALUE_PREFIX + b64.encodeToString(iv) + ":" + b64.encodeToString(ct)
        }.getOrNull()
    }

    companion object {
        const val KEY_FILE = "credential.key"
        const val KEY_PREFIX = "yunx:key:"
        const val VALUE_PREFIX = "yunx:v1:"
        private const val PBKDF2_ITERATIONS = 210_000

        /** 与旧桌面端一致：`yunx-desktop|os.name|os.arch|MachineGuid`。 */
        fun windowsMachineFingerprint(): String {
            val guid = runCatching {
                val proc = ProcessBuilder(
                    "reg", "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid",
                ).redirectErrorStream(true).start()
                val out = proc.inputStream.bufferedReader().use { it.readText() }
                proc.waitFor()
                Regex("MachineGuid\\s+REG_SZ\\s+(\\S+)").find(out)?.groupValues?.get(1)
            }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("MachineGuid 不可用")
            return "yunx-desktop|${System.getProperty("os.name").orEmpty()}|${System.getProperty("os.arch").orEmpty()}|$guid"
        }
    }
}
