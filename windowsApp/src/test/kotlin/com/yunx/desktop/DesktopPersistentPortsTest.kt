// YunX-Unified (云析) · AGPL-3.0-or-later
// 桌面端持久化端口测试：公告已读跨重启保留、旧账号映射到 AccountStore。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
package com.yunx.desktop

import com.yunx.core.account.InMemoryAccountStore
import com.yunx.core.storage.InMemoryKeyValueStorage
import com.yunx.core.storage.migrations.CredentialKind
import com.yunx.core.storage.migrations.LegacyAccount
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopPersistentPortsTest {
    @Test
    fun announcementReadIdsPersistAcrossInstances() {
        val storage = InMemoryKeyValueStorage()
        StorageAnnouncementReadDao(storage).apply {
            markRead("a1")
            markRead("a2")
            markRead("a1")
        }
        assertEquals(setOf("a1", "a2"), StorageAnnouncementReadDao(storage).readIds())
    }

    @Test
    fun legacyAccountsMapToPrimaryAndSecondaryIds() {
        val store = InMemoryAccountStore()
        val sink = DesktopLegacyAccountSink(store)
        sink.upsert(
            LegacyAccount(
                id = "legacy:quark_account:1", platform = "quark", nickname = "旧夸克",
                kind = CredentialKind.COOKIE, credential = mapOf("cookie" to "q=1"), primary = true,
            )
        )
        sink.upsert(
            LegacyAccount(
                id = "legacy:quark_account:2", platform = "quark", nickname = "小号",
                kind = CredentialKind.COOKIE, credential = mapOf("cookie" to "q=2"),
            )
        )
        sink.upsert(
            LegacyAccount(
                id = "legacy:quark_account:3", platform = "quark", nickname = "失效",
                kind = CredentialKind.COOKIE, credential = mapOf("cookie" to "yunx:v1:bad"), invalid = true,
            )
        )
        sink.upsert(
            LegacyAccount(
                id = "legacy:video_account:9", platform = "video:bilibili", nickname = "B站",
                kind = CredentialKind.COOKIE, credential = mapOf("cookie" to "SESSDATA=1"),
            )
        )
        val quark = store.all("quark")
        assertEquals(3, quark.size)
        assertEquals("quark", quark.first { it.isPrimary }.id)
        assertEquals("q=1", quark.first { it.isPrimary }.credentials["cookie"])
        assertEquals("quark:2", quark.first { it.nickname == "小号" }.id)
        assertEquals("true", quark.first { it.nickname == "失效" }.extra["needsRelogin"])
        val video = store.all("video:BILIBILI")
        assertEquals(1, video.size)
        assertTrue(video.single().hasCredential())
    }
}
