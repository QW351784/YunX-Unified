// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 目录浏览 / 路径导航 / 排序 / 缩略图 / 多选批量操作校验，与 5 个网盘设置项联动。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/features/drive/cloud_drive_page.dart、lib/ui/cloud/cloud_widgets.dart
// references/YunX/.../ui/screens/*CloudScreen.kt、references/YunX-Desktop/.../ui/screens/CloudDriveScreen.kt
package com.yunx.core.cloud

/** 支持的批量操作；MOVE 需要目录选择结果，SHARE_CREATE 走 SharePolicy。 */
enum class BatchAction { MOVE, DELETE, CREATE_SHARE, DOWNLOAD_LINK }

/** 列表排序口径，两端一致。 */
enum class CloudSort { NAME, SIZE, CREATED_AT, DIR_FIRST }

/** 操作前置校验结果；不支持批量或参数不合法时给出原因，UI 直接展示。 */
data class OpCheck(val ok: Boolean, val reason: String? = null, val targetDirId: String? = null)

/**
 * 个人网盘页面状态机（纯函数，两端 Compose 共用）。
 * 所有变更返回新实例，方便单测与快照；不持有账号、网络与平台对象。
 */
data class CloudBrowserState(
    val platform: CloudPlatform,
    val path: List<CloudPathNode> = emptyList(),
    val files: List<CloudFileEntry> = emptyList(),
    val selection: Set<String> = emptySet(),
    val quota: QuotaStatus? = null,
    val prefs: CloudDisplayPrefs = CloudDisplayPrefs(),
    val sort: CloudSort = CloudSort.DIR_FIRST,
) {
    val currentDirId: String get() = path.lastOrNull()?.dirId ?: CloudCapabilities.of(platform).rootFid

    /** 进目录：百度用 fidToken，其余用 fid；禁止把文件当目录点进去。 */
    fun enter(file: CloudFileEntry): CloudBrowserState {
        if (!file.isDir) return this
        val id = CloudCapabilities.of(platform).folderId(file)
        return copy(path = path + CloudPathNode(file.name, id), selection = emptySet())
    }

    /** 回到路径中的某一节；index < 0 表示回根目录。 */
    fun navigateTo(index: Int): CloudBrowserState =
        copy(path = if (index < 0) emptyList() else path.take(index + 1), selection = emptySet())

    fun back(): CloudBrowserState = if (path.isEmpty()) this else navigateTo(path.lastIndex - 1)

    fun toggle(fid: String): CloudBrowserState =
        copy(selection = if (fid in selection) selection - fid else selection + fid)

    fun clearSelection(): CloudBrowserState = copy(selection = emptySet())

    /** 列表：目录优先 / 名称 / 大小 / 时间 + 缩略图按设置裁剪。 */
    fun visibleFiles(): List<CloudFileEntry> {
        val sorted = when (sort) {
            CloudSort.NAME -> files.sortedBy { it.name.lowercase() }
            CloudSort.SIZE -> files.sortedByDescending { it.size }
            CloudSort.CREATED_AT -> files.sortedByDescending { it.createdAt }
            CloudSort.DIR_FIRST -> files.sortedWith(compareByDescending<CloudFileEntry> { it.isDir }.thenBy { it.name.lowercase() })
        }
        return if (prefs.thumbnails) sorted else sorted.map { it.copy(thumbnailUrl = null) }
    }

    /** 多选批量动作前置校验（不含网络请求）。 */
    fun checkBatch(action: BatchAction, targetDirId: String? = null): OpCheck {
        if (selection.isEmpty()) return OpCheck(false, "请先选择文件")
        val set = CloudCapabilities.of(platform)
        return when (action) {
            BatchAction.MOVE -> {
                if (!set.cloud) OpCheck(false, set.action(CloudAction.MOVE).reason)
                else if (targetDirId.isNullOrBlank()) OpCheck(false, "请先选择目标目录")
                else if (targetDirId == currentDirId) OpCheck(false, "目标目录不能是当前目录")
                else OpCheck(true, targetDirId = set.normalizeDir(targetDirId))
            }
            BatchAction.DELETE -> if (set.cloud) OpCheck(true) else OpCheck(false, set.action(CloudAction.DELETE).reason)
            BatchAction.CREATE_SHARE -> if (set.shareCreate) OpCheck(true) else OpCheck(false, set.action(CloudAction.SHARE_CREATE).reason)
            BatchAction.DOWNLOAD_LINK -> {
                if (selection.any { fid -> files.firstOrNull { it.fid == fid }?.isDir == true }) {
                    OpCheck(false, "文件夹不能取直链，请先进入目录")
                } else OpCheck(true)
            }
        }
    }
}

/** 目录选择器（移动/转存共用）：只列目录、可逐级进入、不能选到源目录自身或其子级。 */
object CloudFolderPicker {
    fun directories(files: List<CloudFileEntry>): List<CloudFileEntry> = files.filter { it.isDir }

    /** 防止把文件夹移动到自身或自己的子目录里导致的循环。 */
    fun canPick(candidateDirId: String, movingDirIds: Set<String>): Boolean =
        candidateDirId !in movingDirIds

    fun pathLabel(path: List<CloudPathNode>, platform: CloudPlatform): String =
        if (path.isEmpty()) CloudCapabilities.of(platform).platform.label
        else CloudCapabilities.of(platform).platform.label + " / " + path.joinToString(" / ") { it.name }
}

/** 新建文件夹/重命名的名字校验：两端一致，避免各家 API 报错信息不一致。 */
object CloudNames {
    private val FORBIDDEN = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

    fun validate(name: String): String? = when {
        name.isBlank() -> "名称不能为空"
        name.trim() != name -> "名称首尾不能有空格"
        name.any { it in FORBIDDEN } -> "名称不能包含 / \\ : * ? \" < > |"
        name.length > 255 -> "名称过长（最多 255 字符）"
        name == "." || name == ".." -> "名称不合法"
        else -> null
    }

    fun checkCreate(platform: CloudPlatform, name: String): OpCheck {
        val reason = CloudCapabilities.of(platform).action(CloudAction.CREATE_FOLDER).reason
        if (reason != null) return OpCheck(false, reason)
        return validate(name)?.let { OpCheck(false, it) } ?: OpCheck(true)
    }

    fun checkRename(platform: CloudPlatform, name: String): OpCheck = checkCreate(platform, name)
}

/** 隐藏未登录网盘、按 driveOrder 排序的平台列表（设置联动最后一步）。 */
object DriveListPolicy {
    fun visible(
        loggedIn: Set<CloudPlatform>,
        prefs: CloudDisplayPrefs,
        order: List<CloudPlatform> = DriveOrder.parse(prefs.driveOrder),
    ): List<CloudPlatform> = order.filter { !prefs.hideUnlogged || it in loggedIn }
}
