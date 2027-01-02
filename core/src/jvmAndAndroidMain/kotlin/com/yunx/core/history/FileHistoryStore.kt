/*
 * YunX (云析) - Unified shared core, stream 1 (file-backed history & bookmarks).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.history

import com.yunx.core.account.JsonFileSupport
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 解析历史文件存储：`history.json`。只保存轻量摘要，不保存直链/请求头/凭证。 */
class FileHistoryStore(private val file: File) : HistoryStore {
    private val delegate = InMemoryHistoryStore()
    @Volatile private var loaded = false

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        val root = JsonFileSupport.readObject(file)
        val arr = root?.optJSONArray("entries") ?: JSONArray()
        runBlocking {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                delegate.upsert(
                    HistoryEntry(
                        id = id,
                        sourceType = o.optString("sourceType"),
                        platform = o.optString("platform"),
                        link = o.optString("link"),
                        pwd = o.optString("pwd"),
                        title = o.optString("title"),
                        author = o.optString("author"),
                        cover = o.optString("cover"),
                        detail = o.optString("detail"),
                        lastResolvedAt = o.optLong("lastResolvedAt", 0L),
                    )
                )
            }
        }
        loaded = true
    }

    @Synchronized
    private fun persist() {
        val arr = JSONArray()
        for (e in runBlocking { delegate.all() }) {
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("sourceType", e.sourceType)
                    .put("platform", e.platform)
                    .put("link", e.link)
                    .put("pwd", e.pwd)
                    .put("title", e.title)
                    .put("author", e.author)
                    .put("cover", e.cover)
                    .put("detail", e.detail)
                    .put("lastResolvedAt", e.lastResolvedAt)
            )
        }
        JsonFileSupport.writeObject(file, JSONObject().put("version", 1).put("entries", arr))
    }

    override suspend fun all(): List<HistoryEntry> {
        ensureLoaded()
        return delegate.all()
    }

    override suspend fun upsert(entry: HistoryEntry) {
        ensureLoaded()
        delegate.upsert(entry)
        persist()
    }

    override suspend fun delete(ids: Set<String>): Int {
        ensureLoaded()
        val n = delegate.delete(ids)
        if (n > 0) persist()
        return n
    }

    override suspend fun clear() {
        ensureLoaded()
        delegate.clear()
        persist()
    }
}

/** 收藏文件存储：`bookmarks.json`。 */
class FileBookmarkStore(private val file: File) : BookmarkStore {
    private val delegate = InMemoryBookmarkStore()
    @Volatile private var loaded = false

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        val root = JsonFileSupport.readObject(file)
        val arr = root?.optJSONArray("bookmarks") ?: JSONArray()
        val list = ArrayList<Bookmark>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("id", 0L)
            val link = o.optString("link")
            if (id <= 0L || link.isBlank()) continue
            list += Bookmark(
                id = id,
                link = link,
                title = o.optString("title"),
                platform = o.optString("platform"),
                pwd = o.optString("pwd"),
                category = o.optString("category", Bookmark.DEFAULT_CATEGORY),
                homePinned = o.optBoolean("homePinned", false),
                homeLabel = o.optString("homeLabel"),
                createTime = o.optLong("createTime", 0L),
            )
        }
        // 通过公开接口回填，保证 nextId 正确递增
        runBlocking { list.forEach { delegate.upsert(it) } }
        loaded = true
    }

    @Synchronized
    private fun persist() {
        val arr = JSONArray()
        for (b in runBlocking { delegate.all() }) {
            arr.put(
                JSONObject()
                    .put("id", b.id)
                    .put("link", b.link)
                    .put("title", b.title)
                    .put("platform", b.platform)
                    .put("pwd", b.pwd)
                    .put("category", b.category)
                    .put("homePinned", b.homePinned)
                    .put("homeLabel", b.homeLabel)
                    .put("createTime", b.createTime)
            )
        }
        JsonFileSupport.writeObject(file, JSONObject().put("version", 1).put("bookmarks", arr))
    }

    override suspend fun all(): List<Bookmark> {
        ensureLoaded()
        return delegate.all()
    }

    override suspend fun upsert(bookmark: Bookmark): Bookmark {
        ensureLoaded()
        val saved = delegate.upsert(bookmark)
        persist()
        return saved
    }

    override suspend fun delete(id: Long): Boolean {
        ensureLoaded()
        val ok = delegate.delete(id)
        if (ok) persist()
        return ok
    }

    override suspend fun clear() {
        ensureLoaded()
        delegate.clear()
        persist()
    }
}
