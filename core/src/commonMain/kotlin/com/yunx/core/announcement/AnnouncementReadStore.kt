// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 公告已读状态 / 未读角标 / 启动弹窗
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/announcement/AnnouncementReadStore.kt、ui/viewmodel/AnnouncementViewModel.kt
// references/yunx_flutter/lib/data/announcement/announcement_read_store.dart
package com.yunx.core.announcement

import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.SettingsStore

/** 已读口径：DB 里的已读集合 + 偏好里的 lastSeenId（老版本只存后者）。 */
class AnnouncementReadStore(
    private val dao: AnnouncementReadDao,
    private val settings: SettingsStore,
) {
    fun isRead(id: String): Boolean = id in dao.readIds() || id == settings.get(SettingsKeys.ANNOUNCEMENT_LAST_SEEN_ID)
    fun markRead(id: String) {
        dao.markRead(id)
        settings.set(SettingsKeys.ANNOUNCEMENT_LAST_SEEN_ID, id)
    }
    fun unreadCount(list: List<Announcement>): Int = list.count { !isRead(it.id) }

    /** 启动弹窗候选：置顶且未过期、未读，按 sortOrder / 生效时间排序取第一条。 */
    fun popupCandidate(list: List<Announcement>, nowMillis: Long): Announcement? = list
        .filter { it.pinnedAt(nowMillis) && !isRead(it.id) }
        .sortedWith(compareByDescending<Announcement> { it.sortOrder }.thenByDescending { it.effectiveMillis })
        .firstOrNull()

    /** 列表排序：有效置顶优先，其余按生效时间倒序。 */
    fun ordered(list: List<Announcement>, nowMillis: Long): List<Announcement> = list.sortedWith(
        compareByDescending<Announcement> { it.pinnedAt(nowMillis) }
            .thenByDescending { it.sortOrder }
            .thenByDescending { it.effectiveMillis }
    )
}
