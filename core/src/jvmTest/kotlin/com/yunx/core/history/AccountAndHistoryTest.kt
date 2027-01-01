/*
 * YunX (云析) - Unified shared core, stream 1 tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.history

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.InMemoryAccountStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountAndHistoryTest {

    @Test fun firstAccountBecomesPrimaryAndSwitchingWorks() {
        val store = InMemoryAccountStore()
        store.upsert(AccountRecord("quark", "quark", "主", updatedAt = 1))
        assertTrue(store.primary("quark")!!.isPrimary)
        store.upsert(AccountRecord("quark:2", "quark", "次", updatedAt = 2, credentials = mapOf("cookie" to "c=2")))
        assertEquals("quark", store.primary("quark")!!.id)
        store.setPrimary("quark:2")
        assertEquals("quark:2", store.primary("quark")!!.id)
        assertFalse(store.get("quark")!!.isPrimary)
        // 更新主账号记录时不会把主账号标志丢掉
        store.upsert(store.get("quark:2")!!.copy(nickname = "次2", isPrimary = false))
        assertTrue(store.get("quark:2")!!.isPrimary)
        assertTrue(store.remove("quark:2"))
        assertEquals("quark", store.primary("quark")!!.id)
        assertTrue(store.remove("quark"))
        assertNull(store.primary("quark"))
    }

    @Test fun primaryFallsBackToLatestUsableAccount() {
        val store = InMemoryAccountStore()
        store.upsert(AccountRecord("uc:a", "uc", updatedAt = 10))
        store.upsert(AccountRecord("uc:b", "uc", updatedAt = 20, credentials = mapOf("cookie" to "c=1")))
        store.upsert(AccountRecord("uc:c", "uc", updatedAt = 30))
        // 首个会自动主账号，这里手动清掉主标志场景通过 remove 验证回退
        store.remove("uc:a")
        assertEquals("uc:b", store.primary("uc")!!.id)
        assertEquals("video:BILIBILI", AccountRecord.videoPlatform("bilibili"))
        assertTrue(AccountRecord.isVideoPlatform("video:BILIBILI"))
        assertFalse(AccountRecord.isVideoPlatform("quark"))
    }

    @Test fun historyDedupesSortsSearchesAndCapsAt200() = runBlocking {
        val repo = HistoryRepository(InMemoryHistoryStore())
        val a = repo.record(HistoryEntry("", HistoryEntry.SOURCE_DRIVE, "quark", "https://pan.quark.cn/s/a", title = "电影A", lastResolvedAt = 1))
        assertTrue(a.id.startsWith("drive|quark|"))
        repo.record(HistoryEntry("", HistoryEntry.SOURCE_VIDEO, "bilibili", "https://b.com/v", title = "视频B", author = "UP", lastResolvedAt = 2))
        val updated = repo.record(HistoryEntry("", HistoryEntry.SOURCE_DRIVE, "quark", " https://pan.quark.cn/s/a ", title = "电影A新", lastResolvedAt = 3))
        assertEquals(2, repo.all().size)
        assertEquals("电影A新", repo.all().first().title)
        assertEquals(a.id, updated.id)
        assertEquals(1, repo.search("电影A").size)
        assertEquals(1, repo.search("UP").size)
        assertEquals(1, repo.search(sourceType = HistoryEntry.SOURCE_VIDEO).size)
        assertTrue(repo.delete(a.id))
        assertEquals(1, repo.all().size)

        for (i in 1..205) {
            repo.record(HistoryEntry("", HistoryEntry.SOURCE_DRIVE, "uc", "https://drive.uc.cn/s/$i", lastResolvedAt = i.toLong()))
        }
        assertEquals(200, repo.all().size)
        assertEquals(205L, repo.all().first().lastResolvedAt)
        assertEquals(2, repo.deleteMany(repo.all().take(2).map { it.id }))
        repo.clear()
        assertTrue(repo.all().isEmpty())
    }

    @Test fun bookmarksCategoriesPinAndLabel() = runBlocking {
        val repo = BookmarkRepository(InMemoryBookmarkStore())
        val saved = repo.save(Bookmark(link = "  https://pan.quark.cn/s/a ", title = "A", category = ""))
        assertTrue(saved.id > 0)
        assertEquals("https://pan.quark.cn/s/a", saved.link)
        assertEquals("未分类", saved.category)
        assertTrue(Bookmark.PRESET_CATEGORIES.containsAll(listOf("未分类", "视频", "文档", "软件", "音乐", "图片", "压缩包", "其他")))
        val saved2 = repo.save(Bookmark(link = "https://pan.baidu.com/s/1x", category = "视频"))
        assertEquals(1, repo.byCategory("视频").size)
        val pinned = repo.toggleHomePin(saved.id, "首页超长标签")!!
        assertTrue(pinned.homePinned)
        assertEquals("首页", pinned.homeLabel)
        assertEquals(1, repo.homePinned().size)
        assertEquals(2, repo.byCategory(null).size)
        assertTrue(repo.categories().containsAll(Bookmark.PRESET_CATEGORIES))
        assertTrue(repo.delete(saved2.id))
        val unpinned = repo.toggleHomePin(saved.id)!!
        assertFalse(unpinned.homePinned)
        assertNotNull(repo.all().firstOrNull())
        assertNull(repo.toggleHomePin(99999))
    }
}
