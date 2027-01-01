/*
 * YunX (云析) - Unified shared core, stream 1 (accounts).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.account

/**
 * 统一账号记录：10 网盘 + 8 视频平台（GitHub 账号由流 2 管理，不写入本表）。
 *
 * `credentials` 保存平台字段（cookie / accessToken / refreshToken / deviceId / ...），
 * 只在内存和加密备份中使用；禁止写日志。`id` 与旧版备份的 id 规则保持一致：
 * - 单账号平台默认 id=平台 key（quark/uc/xunlei/...）
 * - 多账号用 `<platform>:<suffix>`；视频平台同平台多账号按旧版 id 规则保留。
 */
data class AccountRecord(
    val id: String,
    val platform: String,
    val nickname: String = "",
    val isPrimary: Boolean = false,
    val remark: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val credentials: Map<String, String> = emptyMap(),
    val extra: Map<String, String> = emptyMap(),
) {
    val cookie: String get() = credentials["cookie"].orEmpty()
    val accessToken: String get() = credentials["accessToken"].orEmpty()
    val refreshToken: String get() = credentials["refreshToken"].orEmpty()
    val deviceId: String get() = credentials["deviceId"].orEmpty()
    val password: String get() = credentials["password"].orEmpty()
    val appToken: String get() = credentials["appToken"].orEmpty()
    val accountName: String get() = credentials["account"].orEmpty()

    /** 是否持有可用凭证（决定备份时是否按 onlyLoggedIn 导出）。 */
    fun hasCredential(): Boolean = when {
        platform.startsWith(VIDEO_PREFIX) -> cookie.isNotBlank()
        platform == "xunlei" || platform == "pan123" || platform == "guangya" -> accessToken.isNotBlank()
        platform == "ilanzou" -> appToken.isNotBlank()
        else -> cookie.isNotBlank()
    }

    companion object {
        const val VIDEO_PREFIX = "video:"
        fun videoPlatform(siteKey: String): String = VIDEO_PREFIX + siteKey.uppercase()
        fun isVideoPlatform(platform: String): Boolean = platform.startsWith(VIDEO_PREFIX)
    }
}

/** 账号持久化接口；Android Room / 桌面 sqlite 适配器由平台存储层实现。 */
interface AccountStore {
    fun all(platform: String? = null): List<AccountRecord>
    fun get(id: String): AccountRecord?
    /** 按平台取主账号；无主账号时回退最近更新的可用账号。 */
    fun primary(platform: String): AccountRecord?
    fun upsert(record: AccountRecord)
    fun remove(id: String): Boolean
    fun setPrimary(id: String)
    fun clear()
}

class InMemoryAccountStore(initial: List<AccountRecord> = emptyList()) : AccountStore {
    private val lock = Any()
    private val records = LinkedHashMap<String, AccountRecord>()

    init {
        initial.forEach { upsert(it) }
    }

    override fun all(platform: String?): List<AccountRecord> = synchronized(lock) {
        records.values
            .filter { platform == null || it.platform == platform }
            .sortedWith(compareByDescending<AccountRecord> { it.isPrimary }.thenByDescending { it.updatedAt })
    }

    override fun get(id: String): AccountRecord? = synchronized(lock) { records[id] }

    override fun primary(platform: String): AccountRecord? = synchronized(lock) {
        records.values.filter { it.platform == platform }.let { list ->
            list.firstOrNull { it.isPrimary }
                ?: list.filter { it.hasCredential() }.maxByOrNull { it.updatedAt }
                ?: list.maxByOrNull { it.updatedAt }
        }
    }

    override fun upsert(record: AccountRecord) {
        synchronized(lock) {
            val previous = records[record.id]
            var normalized = record
            if (record.isPrimary) {
                records.replaceAll { _, old ->
                    if (old.platform == record.platform && old.id != record.id) old.copy(isPrimary = false) else old
                }
            } else if (previous?.isPrimary == true) {
                normalized = record.copy(isPrimary = true)
            } else if (records.values.none { it.platform == record.platform && it.isPrimary && it.id != record.id }) {
                // 平台首个账号自动设为主账号，避免多账号界面出现“无主账号”空态。
                normalized = record.copy(isPrimary = true)
            }
            records[normalized.id] = normalized
        }
    }

    override fun remove(id: String): Boolean = synchronized(lock) {
        val removed = records.remove(id) ?: return false
        if (removed.isPrimary) {
            val candidates = records.values.filter { it.platform == removed.platform }
            (candidates.filter { it.hasCredential() }.maxByOrNull { it.updatedAt }
                ?: candidates.maxByOrNull { it.updatedAt })
                ?.let { records[it.id] = it.copy(isPrimary = true) }
        }
        true
    }

    override fun setPrimary(id: String) {
        synchronized(lock) {
            val target = records[id] ?: return
            records.replaceAll { _, old ->
                when {
                    old.id == id -> old.copy(isPrimary = true)
                    old.platform == target.platform -> old.copy(isPrimary = false)
                    else -> old
                }
            }
        }
    }

    override fun clear() {
        synchronized(lock) { records.clear() }
    }
}
