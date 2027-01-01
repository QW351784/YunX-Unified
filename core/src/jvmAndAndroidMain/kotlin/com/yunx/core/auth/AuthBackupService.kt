/*
 * YunX (云析) - Unified shared core, stream 1 (auth backup).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.auth

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.AccountStore
import com.yunx.core.account.InMemoryAccountStore
import com.yunx.core.legacy.data.backup.AuthCrypto
import com.yunx.core.parse.CloudPlatform
import com.yunx.core.parse.VideoSite
import org.json.JSONArray
import org.json.JSONObject

/**
 * `.yunx` 认证备份（与 Android / Flutter 两端旧格式兼容）。
 *
 * 明文 JSON 顶层字段：`app=yunx_auth_backup`, `version=1`, `exportedAt`, `accounts[]`，
 * 可选 `githubToken`（本流不解释，原样带回给流 2 处理）。
 * 加密串格式：Base64(`YUNX_AUTH_V2` + salt16 + iv12 + AES-GCM 密文/tag)，PBKDF2-HMAC-SHA256
 * 210000 次；解密兼容 V1（10000 次）。实现直接复用经审计的 [AuthCrypto]。
 */
class AuthBackupService {
    companion object {
        const val APP_TAG = "yunx_auth_backup"
        const val VERSION = 1
        const val VIDEO_PREFIX = AccountRecord.VIDEO_PREFIX

        fun exportJson(
            store: AccountStore,
            onlyLoggedIn: Boolean = true,
            githubToken: String? = null,
        ): String {
            val accounts = JSONArray()
            store.all().forEach { record ->
                if (onlyLoggedIn && !record.hasCredential()) return@forEach
                val obj = JSONObject()
                    .put("platform", record.platform)
                    .put("nickname", record.nickname)
                    .put("updatedAt", record.updatedAt)
                if (AccountRecord.isVideoPlatform(record.platform)) {
                    obj.put("id", record.id)
                        .put("cookie", record.cookie)
                        .put("isPrimary", record.isPrimary)
                        .put("remark", record.remark)
                } else {
                    when (record.platform) {
                        "quark", "uc", "baidu", "pan115", "lanzou" -> {
                                    obj.put("cookie", record.cookie)
                        }
                        "c139" -> {
                                    obj.put("cookie", record.cookie)
                                .put("authorization", record.credentials["authorization"].orEmpty())
                        }
                        "xunlei" -> {
                            obj.put("accessToken", record.accessToken)
                                .put("refreshToken", record.refreshToken)
                                .put("deviceId", record.deviceId)
                                .put("captchaToken", record.credentials["captchaToken"].orEmpty())
                                .put("authType", record.credentials["authType"].orEmpty())
                        }
                        "pan123" -> {
                            obj.put("accessToken", record.accessToken)
                                .put("account", record.accountName)
                        }
                        "guangya" -> {
                            obj.put("accessToken", record.accessToken)
                                .put("refreshToken", record.refreshToken)
                                .put("deviceId", record.deviceId)
                                .put("deviceSign", record.credentials["deviceSign"].orEmpty())
                                .put("account", record.accountName)
                        }
                        "ilanzou" -> {
                            obj.put("appToken", record.appToken)
                                .put("uuid", record.credentials["uuid"].orEmpty())
                                .put("account", record.accountName)
                                .put("password", record.password)
                                .put("userId", record.credentials["userId"].orEmpty())
                        }
                        else -> return@forEach
                    }
                }
                accounts.put(obj)
            }
            val root = JSONObject()
                .put("app", APP_TAG)
                .put("version", VERSION)
                .put("exportedAt", System.currentTimeMillis())
                .put("accounts", accounts)
            if (!githubToken.isNullOrBlank()) root.put("githubToken", githubToken)
            return root.toString(2)
        }

        /** 导出加密备份；password 至少 8 位，否则抛出 IllegalArgumentException。 */
        fun exportEncrypted(
            store: AccountStore,
            password: String,
            onlyLoggedIn: Boolean = true,
            githubToken: String? = null,
        ): String {
            require(password.length >= 8) { "备份口令至少 8 位" }
            return AuthCrypto.encrypt(exportJson(store, onlyLoggedIn, githubToken), password)
        }

        fun importJson(store: AccountStore, json: String): ImportResult {
            val root = runCatching { JSONObject(json) }.getOrElse {
                throw IllegalArgumentException("认证备份文件不是有效 JSON")
            }
            if (root.optString("app") != APP_TAG) {
                throw IllegalArgumentException("不是有效的 YunX 认证备份文件")
            }
            val accounts = root.optJSONArray("accounts") ?: return ImportResult(0, root.optString("githubToken").ifBlank { null })
            var count = 0
            for (i in 0 until accounts.length()) {
                val obj = accounts.optJSONObject(i) ?: continue
                val record = parseRecord(obj) ?: continue
                store.upsert(record)
                count++
            }
            return ImportResult(count, root.optString("githubToken").ifBlank { null })
        }

        /** 导入明文或加密备份：password 非空时先解密，空则按明文 JSON 解析。 */
        fun import(store: AccountStore, content: String, password: String? = null): ImportResult {
            val json = if (password.isNullOrBlank()) content else AuthCrypto.decrypt(content, password)
            return importJson(store, json)
        }

        fun isEncrypted(content: String): Boolean = AuthCrypto.isEncrypted(content)

        private fun parseRecord(obj: JSONObject): AccountRecord? {
            val platform = obj.optString("platform").trim()
            if (platform.isBlank()) return null
            val nickname = obj.optString("nickname")
            val updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
            if (platform.startsWith(VIDEO_PREFIX)) {
                val name = platform.removePrefix(VIDEO_PREFIX)
                if (VideoSite.fromKey(name) == null) return null
                val cookie = obj.optString("cookie")
                if (cookie.isBlank()) return null
                val id = obj.optString("id").ifBlank { name }
                return AccountRecord(
                    id = id,
                    platform = VIDEO_PREFIX + name.uppercase(),
                    nickname = nickname,
                    isPrimary = obj.optBoolean("isPrimary", false),
                    remark = obj.optString("remark"),
                    updatedAt = updatedAt,
                    credentials = mapOf("cookie" to cookie),
                )
            }
            val cloud = CloudPlatform.fromKey(platform) ?: return null
            val key = cloud.key
            val creds = linkedMapOf<String, String>()
            fun putIfNotBlank(k: String, v: String) { if (v.isNotBlank()) creds[k] = v }
            when (key) {
                "quark", "uc", "baidu", "pan115", "lanzou" -> {
                    putIfNotBlank("cookie", obj.optString("cookie"))
                    if (creds["cookie"].isNullOrBlank()) return null
                }
                "c139" -> {
                    putIfNotBlank("cookie", obj.optString("cookie"))
                    putIfNotBlank("authorization", obj.optString("authorization"))
                    if (creds["cookie"].isNullOrBlank()) return null
                }
                "xunlei" -> {
                    putIfNotBlank("accessToken", obj.optString("accessToken"))
                    putIfNotBlank("refreshToken", obj.optString("refreshToken"))
                    putIfNotBlank("deviceId", obj.optString("deviceId"))
                    putIfNotBlank("captchaToken", obj.optString("captchaToken"))
                    putIfNotBlank("authType", obj.optString("authType"))
                    if (creds["accessToken"].isNullOrBlank()) return null
                }
                "pan123" -> {
                    putIfNotBlank("accessToken", obj.optString("accessToken"))
                    putIfNotBlank("account", obj.optString("account"))
                    if (creds["accessToken"].isNullOrBlank()) return null
                }
                "guangya" -> {
                    putIfNotBlank("accessToken", obj.optString("accessToken"))
                    putIfNotBlank("refreshToken", obj.optString("refreshToken"))
                    putIfNotBlank("deviceId", obj.optString("deviceId"))
                    putIfNotBlank("deviceSign", obj.optString("deviceSign"))
                    putIfNotBlank("account", obj.optString("account"))
                    if (creds["accessToken"].isNullOrBlank()) return null
                }
                "ilanzou" -> {
                    putIfNotBlank("appToken", obj.optString("appToken"))
                    putIfNotBlank("uuid", obj.optString("uuid"))
                    putIfNotBlank("account", obj.optString("account"))
                    putIfNotBlank("password", obj.optString("password"))
                    putIfNotBlank("userId", obj.optString("userId"))
                    if (creds["appToken"].isNullOrBlank()) return null
                }
            }
            return AccountRecord(
                id = key,
                platform = key,
                nickname = nickname,
                isPrimary = obj.optBoolean("isPrimary", false),
                remark = obj.optString("remark"),
                updatedAt = updatedAt,
                credentials = creds,
            )
        }
    }
}

data class ImportResult(val restoredCount: Int, val githubToken: String?)
