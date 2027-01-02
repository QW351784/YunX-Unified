/*
 * YunX (云析) - Unified shared core, stream 1 tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.history

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.FileAccountStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PersistenceStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("yunx-store-test").toFile()

    @Test fun accountStorePersistsAcrossRestart() {
        val dir = tempDir()
        val file = File(dir, "accounts.json")
        val store = FileAccountStore(file)
        store.upsert(AccountRecord("quark", "quark", "主号", credentials = mapOf("cookie" to "q=1"), updatedAt = 10))
        store.upsert(AccountRecord("quark:2", "quark", "小号", credentials = mapOf("cookie" to "q=2"), updatedAt = 20))
        store.upsert(AccountRecord("uc", "uc", "UC", credentials = mapOf("cookie" to "u=1"), updatedAt = 30))
        store.setPrimary("quark:2")

        val reloaded = FileAccountStore(file)
        assertEquals(3, reloaded.all().size)
        assertEquals("quark:2", reloaded.primary("quark")!!.id)
        assertEquals("q=2", reloaded.get("quark:2")!!.cookie)
        assertEquals("UC", reloaded.primary("uc")!!.nickname)
        assertTrue(reloaded.get("quark:2")!!.isPrimary)
        assertFalse(reloaded.get("quark")!!.isPrimary)

        assertTrue(reloaded.remove("quark:2"))
        val third = FileAccountStore(file)
        assertEquals("quark", third.primary("quark")!!.id)
        assertTrue(third.get("quark")!!.isPrimary)

        third.clear()
        assertTrue(FileAccountStore(file).all().isEmpty())
    }

    @Test fun historyStorePersistsAndKeepsSummaryOnly() = runBlocking {
        val dir = tempDir()
        val file = File(dir, "history.json")
        val store = FileHistoryStore(file)
        val repo = HistoryRepository(store)
        val a = repo.record(
            HistoryEntry("", HistoryEntry.SOURCE_DRIVE, "quark", "https://pan.quark.cn/s/a", title = "电影A", pwd = "1234", lastResolvedAt = 100)
        )
        repo.record(
            HistoryEntry("", HistoryEntry.SOURCE_VIDEO, "bilibili", "https://b.com/v", title = "视频B", author = "UP", lastResolvedAt = 200)
        )
        val reloaded = HistoryRepository(FileHistoryStore(file))
        assertEquals(2, reloaded.all().size)
        assertEquals("视频B", reloaded.all().first().title)
        val persisted = reloaded.all().first { it.id == a.id }
        assertEquals("1234", persisted.pwd)
        assertEquals(100L, persisted.lastResolvedAt)
        assertTrue(reloaded.delete(a.id))
        assertEquals(1, HistoryRepository(FileHistoryStore(file)).all().size)
        reloaded.clear()
        assertTrue(FileHistoryStore(file).all().isEmpty())
    }

    @Test fun bookmarkStorePersistsNextIdAndPin() = runBlocking {
        val dir = tempDir()
        val file = File(dir, "bookmarks.json")
        val store = FileBookmarkStore(file)
        val repo = BookmarkRepository(store)
        val first = repo.save(Bookmark(link = "https://pan.quark.cn/s/a", title = "A", category = "视频"))
        val second = repo.save(Bookmark(link = "https://pan.baidu.com/s/1x", title = "B"))
        repo.toggleHomePin(first.id, "首页标签")
        val reloaded = BookmarkRepository(FileBookmarkStore(file))
        assertEquals(2, reloaded.all().size)
        assertEquals(1, reloaded.homePinned().size)
        assertEquals("首页", reloaded.homePinned().first().homeLabel)
        assertEquals("视频", reloaded.all().first { it.id == first.id }.category)
        val third = reloaded.save(Bookmark(link = "https://drive.uc.cn/s/c"))
        assertTrue(third.id > second.id)
        assertTrue(reloaded.delete(first.id))
        assertEquals(2, BookmarkRepository(FileBookmarkStore(file)).all().size)
    }

    @Test fun corruptFilesAreQuarantinedAndStartEmpty() = runBlocking {
        val dir = tempDir()
        val accountFile = File(dir, "accounts.json").apply { writeText("{not-json") }
        val historyFile = File(dir, "history.json").apply { writeText("garbage") }
        val bookmarkFile = File(dir, "bookmarks.json").apply { writeText("{\"version\":1,\"bookmarks\":[]}") }
        assertTrue(FileAccountStore(accountFile).all().isEmpty())
        assertTrue(File(accountFile.parentFile, accountFile.name + ".corrupt").exists())
        assertTrue(FileHistoryStore(historyFile).all().isEmpty())
        assertTrue(File(historyFile.parentFile, historyFile.name + ".corrupt").exists())
        assertTrue(FileBookmarkStore(bookmarkFile).all().isEmpty())
        assertFalse(File(bookmarkFile.parentFile, bookmarkFile.name + ".corrupt").exists())

        // 损坏后仍可正常写入新数据并重新读取
        val store = FileAccountStore(accountFile)
        store.upsert(AccountRecord("uc", "uc", credentials = mapOf("cookie" to "u=1")))
        assertNotNull(FileAccountStore(accountFile).get("uc"))
        assertNull(FileAccountStore(accountFile).get("quark"))
    }
}
