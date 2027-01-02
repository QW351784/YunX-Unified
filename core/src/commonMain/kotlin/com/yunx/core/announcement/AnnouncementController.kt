// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 公告控制器（列表/详情/启动弹窗/未读角标）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../ui/viewmodel/AnnouncementViewModel.kt
// references/yunx_flutter/lib/features/announcements/announcement_controller.dart
package com.yunx.core.announcement

import com.yunx.core.storage.Clock

/** 两端公告页与弹窗共用的状态机（不依赖 Compose / ViewModel 平台类）。 */
class AnnouncementController(
    private val api: AnnouncementApiClient,
    private val readStore: AnnouncementReadStore,
    private val clock: Clock,
) {
    private val detailCache = LinkedHashMap<String, Announcement>()
    private var page: AnnouncementPage = AnnouncementPage()
    private var lastError: String? = null
    /** 列表接口有启动计数副作用：只在启动检查 / 手动刷新 / 翻页时调用，绝不轮询。 */
    private var startupChecked = false

    fun list(): List<Announcement> = readStore.ordered(page.list, clock.nowMillis())
    fun hasMore(): Boolean = page.hasMore
    fun unreadBadge(): Int = readStore.unreadCount(page.list)
    fun error(): String? = lastError
    fun cachedDetail(id: String): Announcement? = detailCache[id]

    /** 启动检查：进程内只执行一次。 */
    fun checkOnStartup(): Announcement? {
        if (startupChecked) return null
        startupChecked = true
        if (!load(page = 1)) return null
        val candidate = readStore.popupCandidate(page.list, clock.nowMillis())
        if (candidate != null) readStore.markRead(candidate.id)
        return candidate
    }

    fun refresh(): Boolean = load(page = 1)
    fun loadMore(): Boolean = if (page.hasMore) load(page = page.page + 1) else false

    /** 详情会让 viewCount +1，因此按 id 缓存，避免重组/返回时重复请求。 */
    fun detail(id: String): AnnouncementResult<Announcement> {
        detailCache[id]?.let { return AnnouncementResult.Success(it) }
        return when (val result = api.fetchDetail(id)) {
            is AnnouncementResult.Success -> {
                detailCache[id] = result.data
                readStore.markRead(id)
                result
            }
            is AnnouncementResult.Failure -> { lastError = result.message; result }
        }
    }

    fun markRead(id: String) = readStore.markRead(id)

    private fun load(page: Int): Boolean = when (val result = api.fetchPage(page)) {
        is AnnouncementResult.Success -> {
            lastError = null
            this.page = if (page == 1) result.data
                else AnnouncementPage(result.data.total, page, result.data.pageSize, result.data.totalPages, result.data.hasMore, this.page.list + result.data.list)
            true
        }
        is AnnouncementResult.Failure -> { lastError = result.message; false }
    }
}
