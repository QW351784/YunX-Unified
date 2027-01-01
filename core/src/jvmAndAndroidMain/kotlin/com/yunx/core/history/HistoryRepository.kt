/*
 * YunX (云析) - Unified shared core, stream 1 (history & bookmarks).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.history

/** 解析历史条目（与旧版 Room `resolve_history` 字段一致；不保存直链和请求头）。 */
data class HistoryEntry(
    val id: String,
    val sourceType: String,
    val platform: String,
    val link: String,
    val pwd: String = "",
    val title: String = "",
    val author: String = "",
    val cover: String = "",
    val detail: String = "",
    val lastResolvedAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val SOURCE_DRIVE = "DRIVE"
        const val SOURCE_VIDEO = "VIDEO"
        const val SOURCE_GITHUB = "GITHUB"
        const val MAX_ENTRIES = 200

        /** 稳定主键：同一平台 + 同一链接（去空白）重复解析只更新原记录。 */
        fun stableId(sourceType: String, platform: String, link: String): String =
            "${sourceType.lowercase()}|${platform.lowercase()}|${link.trim()}"
    }
}

interface HistoryStore {
    suspend fun all(): List<HistoryEntry>
    suspend fun upsert(entry: HistoryEntry)
    suspend fun delete(ids: Set<String>): Int
    suspend fun clear()
}

class InMemoryHistoryStore(initial: List<HistoryEntry> = emptyList()) : HistoryStore {
    private val lock = Any()
    private val map = LinkedHashMap<String, HistoryEntry>()

    init { initial.forEach { map[it.id] = it } }

    override suspend fun all(): List<HistoryEntry> = synchronized(lock) {
        map.values.sortedWith(compareByDescending<HistoryEntry> { it.lastResolvedAt }.thenByDescending { it.id })
    }

    override suspend fun upsert(entry: HistoryEntry) {
        synchronized(lock) { map[entry.id] = entry }
    }

    override suspend fun delete(ids: Set<String>): Int = synchronized(lock) {
        var n = 0
        ids.forEach { if (map.remove(it) != null) n++ }
        n
    }

    override suspend fun clear() = synchronized(lock) { map.clear() }
}

/** 解析历史仓库：去重、按最近成功时间倒序、最多保留 [HistoryEntry.MAX_ENTRIES] 条。 */
class HistoryRepository(private val store: HistoryStore) {

    suspend fun all(): List<HistoryEntry> = store.all().take(HistoryEntry.MAX_ENTRIES)

    suspend fun record(entry: HistoryEntry): HistoryEntry {
        val normalized = entry.copy(
            id = entry.id.ifBlank { HistoryEntry.stableId(entry.sourceType, entry.platform, entry.link) },
            link = entry.link.trim(),
            lastResolvedAt = if (entry.lastResolvedAt > 0) entry.lastResolvedAt else System.currentTimeMillis(),
        )
        store.upsert(normalized)
        val overflow = store.all().drop(HistoryEntry.MAX_ENTRIES)
        if (overflow.isNotEmpty()) store.delete(overflow.map { it.id }.toSet())
        return normalized
    }

    /**
     * 搜索筛选：query 对 title/author/platform/link 做忽略大小写包含匹配；
     * sourceType / platform 为空表示不过滤。
     */
    suspend fun search(query: String = "", sourceType: String? = null, platform: String? = null): List<HistoryEntry> {
        val q = query.trim().lowercase()
        return all().filter { e ->
            (sourceType.isNullOrBlank() || e.sourceType.equals(sourceType, ignoreCase = true)) &&
                (platform.isNullOrBlank() || e.platform.equals(platform, ignoreCase = true)) &&
                (q.isEmpty() ||
                    e.title.lowercase().contains(q) ||
                    e.author.lowercase().contains(q) ||
                    e.platform.lowercase().contains(q) ||
                    e.link.lowercase().contains(q))
        }
    }

    suspend fun delete(id: String): Boolean = store.delete(setOf(id)) > 0

    suspend fun deleteMany(ids: Collection<String>): Int =
        if (ids.isEmpty()) 0 else store.delete(ids.toSet())

    suspend fun clear() = store.clear()
}

/** 网盘链接收藏（与旧版 `bookmark` 表字段及预置分类保持一致）。 */
data class Bookmark(
    val id: Long = 0,
    val link: String,
    val title: String = "",
    val platform: String = "",
    val pwd: String = "",
    val category: String = DEFAULT_CATEGORY,
    val homePinned: Boolean = false,
    val homeLabel: String = "",
    val createTime: Long = System.currentTimeMillis(),
) {
    companion object {
        const val DEFAULT_CATEGORY = "未分类"
        val PRESET_CATEGORIES = listOf(DEFAULT_CATEGORY, "视频", "文档", "软件", "音乐", "图片", "压缩包", "其他")
    }
}

interface BookmarkStore {
    suspend fun all(): List<Bookmark>
    suspend fun upsert(bookmark: Bookmark): Bookmark
    suspend fun delete(id: Long): Boolean
    suspend fun clear()
}

class InMemoryBookmarkStore(initial: List<Bookmark> = emptyList()) : BookmarkStore {
    private val lock = Any()
    private val map = LinkedHashMap<Long, Bookmark>()
    private var nextId = 1L

    init {
        initial.forEach {
            val id = if (it.id > 0) it.id else nextId++
            map[id] = it.copy(id = id)
            if (id >= nextId) nextId = id + 1
        }
    }

    override suspend fun all(): List<Bookmark> = synchronized(lock) {
        map.values.sortedWith(compareByDescending<Bookmark> { it.createTime }.thenByDescending { it.id })
    }

    override suspend fun upsert(bookmark: Bookmark): Bookmark = synchronized(lock) {
        val id = if (bookmark.id > 0) bookmark.id else nextId++
        val saved = bookmark.copy(id = id, link = bookmark.link.trim())
        if (id >= nextId) nextId = id + 1
        map[id] = saved
        saved
    }

    override suspend fun delete(id: Long): Boolean = synchronized(lock) { map.remove(id) != null }

    override suspend fun clear() = synchronized(lock) { map.clear() }
}

class BookmarkRepository(private val store: BookmarkStore) {
    suspend fun all(): List<Bookmark> = store.all()

    suspend fun save(bookmark: Bookmark): Bookmark {
        val category = bookmark.category.ifBlank { Bookmark.DEFAULT_CATEGORY }
        return store.upsert(bookmark.copy(category = category, homeLabel = bookmark.homeLabel.trim().take(2)))
    }

    suspend fun byCategory(category: String? = null): List<Bookmark> =
        all().filter { category.isNullOrBlank() || it.category == category }

    suspend fun homePinned(): List<Bookmark> = all().filter { it.homePinned }

    suspend fun categories(): List<String> =
        (Bookmark.PRESET_CATEGORIES + all().map { it.category }).distinct()

    suspend fun toggleHomePin(id: Long, label: String? = null): Bookmark? {
        val current = all().firstOrNull { it.id == id } ?: return null
        return store.upsert(
            current.copy(
                homePinned = !current.homePinned,
                homeLabel = label?.trim()?.take(2) ?: current.homeLabel,
            )
        )
    }

    suspend fun delete(id: Long): Boolean = store.delete(id)
    suspend fun clear() = store.clear()
}
