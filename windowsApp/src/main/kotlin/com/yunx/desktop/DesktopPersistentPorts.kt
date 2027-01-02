// YunX-Unified (云析) · AGPL-3.0-or-later
// 桌面端持久化端口：公告已读持久化、旧账号迁移写入统一 AccountStore。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
package com.yunx.desktop

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.AccountStore
import com.yunx.core.announcement.AnnouncementReadDao
import com.yunx.core.storage.KeyValueStorage
import com.yunx.core.storage.migrations.LegacyAccount
import com.yunx.core.storage.migrations.LegacyAccountSink

/** 公告已读 ID 持久化到设置存储（跨重启记住，不再每次启动重新提示）。 */
class StorageAnnouncementReadDao(private val storage: KeyValueStorage) : AnnouncementReadDao {
    override fun readIds(): Set<String> =
        storage.read(KEY)?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

    override fun markRead(id: String) {
        val next = LinkedHashSet(readIds()).apply { add(id) }
        storage.write(KEY, next.joinToString("\n"))
    }

    companion object { const val KEY = "announcement.readIds" }
}

/** 旧三端迁移出的账号写入统一 AccountStore：凭证完整保留，解不开的密文标 needsRelogin。 */
class DesktopLegacyAccountSink(private val store: AccountStore) : LegacyAccountSink {
    override fun upsert(account: LegacyAccount) {
        val platform = normalizePlatform(account.platform)
        if (platform.isBlank() || account.credential.isEmpty()) return
        val rawId = account.id.substringAfterLast(':')
        val id = if (account.primary || store.primary(platform) == null) platform else "$platform:$rawId"
        val extra = buildMap {
            if (account.invalid) put("needsRelogin", "true")
            if (account.remark.isNotBlank()) put("legacyRemark", account.remark)
        }
        store.upsert(
            AccountRecord(
                id = id,
                platform = platform,
                nickname = account.nickname,
                isPrimary = account.primary,
                remark = account.remark,
                credentials = account.credential,
                extra = extra,
            )
        )
    }

    private fun normalizePlatform(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(AccountRecord.VIDEO_PREFIX)) return trimmed.lowercase()
        val site = trimmed.removePrefix(AccountRecord.VIDEO_PREFIX)
        return AccountRecord.videoPlatform(site)
    }
}
