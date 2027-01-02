// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/features/drive
// 云盘页状态机：只依赖 core/cloud，两端共用同一套导航/多选/能力/设置联动口径。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/features/drive/cloud_drive_page.dart
// references/YunX-Desktop/.../ui/viewmodel/*CloudViewModel.kt
package com.yunx.android.features.drive

import com.yunx.core.cloud.BatchAction
import com.yunx.core.cloud.CloudActionAvailability
import com.yunx.core.cloud.CloudBrowserState
import com.yunx.core.cloud.CloudDisplayPrefs
import com.yunx.core.cloud.CloudException
import com.yunx.core.cloud.CloudFileEntry
import com.yunx.core.cloud.CloudPageModel
import com.yunx.core.cloud.CloudPlatform
import com.yunx.core.cloud.CloudProviderRegistry
import com.yunx.core.cloud.CloudSettingsReader
import com.yunx.core.cloud.ShareCreateRequest
import com.yunx.core.cloud.ShareInfo
import com.yunx.core.cloud.SharePolicy

/** 页面状态 + 动作的统一入口；Compose 只订阅 onState 回调，不碰 Provider 内部。 */
class CloudDriveViewModel(
    private val registry: CloudProviderRegistry,
    private val settings: CloudSettingsReader,
    private val accountId: () -> String,
    private val onState: (CloudBrowserState) -> Unit = {},
) {
    var platform: CloudPlatform = CloudPlatform.QUARK
        private set
    var state: CloudBrowserState = CloudBrowserState(platform, prefs = CloudDisplayPrefs.read(settings))
        private set
    var lastError: String? = null
        private set
    var lastShare: ShareInfo? = null
        private set

    private fun update(next: CloudBrowserState) { state = next; onState(next) }

    fun open(platform: CloudPlatform) {
        this.platform = platform
        update(CloudBrowserState(platform, prefs = CloudDisplayPrefs.read(settings)))
        refresh()
    }

    /** 刷新列表与配额；能力不支持时 just 记录原因，不抛崩溃。 */
    fun refresh() {
        runGuarded {
            val spec = registry.spec(platform)
            val id = accountId()
            val files = spec.listFiles(id, state.currentDirId)
            update(state.copy(files = files, quota = spec.quota(id)))
        }
    }

    fun enter(file: CloudFileEntry) { update(state.enter(file)); refresh() }
    fun navigateTo(index: Int) { update(state.navigateTo(index)); refresh() }
    fun back() { update(state.back()); refresh() }
    fun toggle(file: CloudFileEntry) = update(state.toggle(file.fid))
    fun clearSelection() = update(state.clearSelection())
    fun setSort(sort: com.yunx.core.cloud.CloudSort) = update(state.copy(sort = sort))

    fun actions(downloadFinished: Boolean = false): List<CloudActionAvailability> =
        CloudPageModel.actions(state, downloadFinished = downloadFinished)

    fun createFolder(name: String) = runGuarded {
        registry.spec(platform).createFolder(accountId(), state.currentDirId, name); refresh()
    }
    fun rename(file: CloudFileEntry, newName: String) = runGuarded {
        registry.spec(platform).rename(accountId(), file, newName); clearSelection(); refresh()
    }
    fun move(toDirId: String) = runGuarded {
        val check = state.checkBatch(BatchAction.MOVE, toDirId)
        if (!check.ok) { lastError = check.reason; return@runGuarded }
        registry.spec(platform).move(accountId(), selected(), check.targetDirId!!); clearSelection(); refresh()
    }
    fun deleteSelected() = runGuarded {
        registry.spec(platform).delete(accountId(), selected()); clearSelection(); refresh()
    }
    fun createShare(request: ShareCreateRequest) = runGuarded {
        lastShare = registry.spec(platform).createShare(accountId(), request)
        clearSelection()
    }
    fun directLinkFile(): com.yunx.core.api.DirectDownloadLink? = runCatching {
        registry.spec(platform).downloadLink(accountId(), selected().first())
    }.getOrNull()

    fun previewTarget() = selected().firstOrNull()?.let { file ->
        val link = runCatching { registry.spec(platform).downloadLink(accountId(), file) }.getOrNull()
        link?.let { CloudPageModel.previewRequest(file, it) }
    }

    fun shareExpireOptions() = SharePolicy.expireOptions(platform)
    fun showPasscodeInput() = SharePolicy.showPasscodeInput(platform)
    fun saveGuardReason() = SharePolicy.saveGuard(platform).reason

    private fun selected(): List<CloudFileEntry> = state.files.filter { it.fid in state.selection }

    private inline fun runGuarded(block: () -> Unit): Boolean = try {
        lastError = null; block(); true
    } catch (e: CloudException) {
        lastError = e.message; false
    } catch (e: Exception) {
        lastError = e.message ?: "操作失败"; false
    }
}
