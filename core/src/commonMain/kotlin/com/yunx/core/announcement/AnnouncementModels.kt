// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 公告模型
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/announcement/AnnouncementApi.kt
// references/yunx_flutter/lib/data/announcement/announcement_models.dart
package com.yunx.core.announcement

/** 发布者：服务端可能只给 name，也可能完全没有 publisher。 */
data class Publisher(val name: String, val avatarUrl: String?)

/** 列表接口不带 content，详情接口才返回完整正文。 */
data class Announcement(
    val id: String,
    val title: String,
    val summary: String,
    val content: String? = null,
    val coverImage: String? = null,
    val images: List<String> = emptyList(),
    val publishAt: String? = null,
    val author: String = "",
    val viewCount: Long = 0,
    val publisher: Publisher = Publisher("", null),
    val isPinned: Boolean = false,
    val pinnedAt: String? = null,
    val pinExpireAt: String? = null,
    val sortOrder: Int = 0,
    val createdAt: String? = null,
    val updatedAt: String? = null,
) {
    /** 与 Kotlin 版 effectiveMillis 同口径：优先 publishAt，缺失回落 createdAt。 */
    val effectiveMillis: Long get() = AnnouncementTime.parse(publishAt) ?: AnnouncementTime.parse(createdAt) ?: 0L
    val displayPublisher: String get() = publisher.name.ifEmpty { author }
    /** 置顶是否仍在有效期（无过期时间 = 长期置顶）。 */
    fun pinnedAt(nowMillis: Long): Boolean =
        isPinned && (AnnouncementTime.parse(pinExpireAt)?.let { it > nowMillis } ?: true)
}

data class AnnouncementPage(
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 100,
    val totalPages: Int = 0,
    val hasMore: Boolean = false,
    val list: List<Announcement> = emptyList(),
)

/** 成功与否看响应体 success 字段，不能只看 HTTP 码（文档 §1.1）。 */
sealed interface AnnouncementResult<out T> {
    data class Success<T>(val data: T) : AnnouncementResult<T>
    data class Failure(val message: String) : AnnouncementResult<Nothing>
}

/** 公告客户端：列表有启动计数副作用，不轮询；详情会让 viewCount +1，结果须按 id 缓存。 */
interface AnnouncementApiClient {
    fun fetchPage(page: Int = 1, pageSize: Int = 100): AnnouncementResult<AnnouncementPage>
    fun fetchDetail(id: String): AnnouncementResult<Announcement>
}

/** 已读存储（DB 表 announcement_reads 由 AI-5 的 YunxDbSchema 建，AI-1 业务 DAO 可实现）。 */
interface AnnouncementReadDao {
    fun readIds(): Set<String>
    fun markRead(id: String)
}
class InMemoryAnnouncementReadDao : AnnouncementReadDao {
    private val ids = LinkedHashSet<String>()
    override fun readIds(): Set<String> = ids.toSet()
    override fun markRead(id: String) { ids.add(id) }
}
