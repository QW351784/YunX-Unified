// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/cloud
// 桌面云盘状态机：与 Android CloudDriveViewModel 共用 core/cloud 的导航/能力/设置联动口径。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX-Desktop/.../ui/viewmodel/*CloudViewModel.kt、ui/screens/CloudDriveScreen.kt
package com.yunx.desktop.features.cloud

import com.yunx.core.cloud.BatchAction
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

/** 桌面补齐原先缺失的缩略图/上传/预览入口，语义与 Android 端一致。 */
class DesktopCloudViewModel(
    private val registry: CloudProviderRegistry,
    private val settings: CloudSettingsReader,
    private val accountId: () -> String,
    private val onState: (CloudBrowserState) -> Unit = {},
) {
    var platform = CloudPlatform.QUARK
        private set
    var state = CloudBrowserState(platform, prefs = CloudDisplayPrefs.read(settings))
        private set
    var lastError: String? = null
        private set
    var lastShare: ShareInfo? = null
        private set

    private fun update(next: CloudBrowserState) { state = next; onState(next) }
    private inline fun guarded(block: () -> Unit): Boolean = try {
        lastError = null; block(); true
    } catch (e: CloudException) { lastError = e.message; false }
      catch (e: Exception) { lastError = e.message ?: "操作失败"; false }

    fun open(platform: CloudPlatform) { this.platform = platform; update(CloudBrowserState(platform, prefs = CloudDisplayPrefs.read(settings))); refresh() }
    fun refresh() = guarded {
        val spec = registry.spec(platform); val id = accountId()
        update(state.copy(files = spec.listFiles(id, state.currentDirId), quota = spec.quota(id)))
    }
    fun enter(file: CloudFileEntry) { update(state.enter(file)); refresh() }
    fun back() { update(state.back()); refresh() }
    fun toggle(fid: String) = update(state.toggle(fid))
    fun clearSelection() = update(state.clearSelection())
    fun setSort(sort: com.yunx.core.cloud.CloudSort) = update(state.copy(sort = sort))
    fun selected(): List<CloudFileEntry> = state.files.filter { it.fid in state.selection }
    fun actions() = CloudPageModel.actions(state)

    fun createFolder(name: String) = guarded { registry.spec(platform).createFolder(accountId(), state.currentDirId, name); refresh() }
    fun rename(file: CloudFileEntry, name: String) = guarded { registry.spec(platform).rename(accountId(), file, name); clearSelection(); refresh() }
    fun move(toDirId: String) = guarded {
        val check = state.checkBatch(BatchAction.MOVE, toDirId)
        if (!check.ok) { lastError = check.reason; return@guarded }
        registry.spec(platform).move(accountId(), selected(), check.targetDirId!!); clearSelection(); refresh()
    }
    fun delete() = guarded { registry.spec(platform).delete(accountId(), selected()); clearSelection(); refresh() }
    fun createShare(request: ShareCreateRequest) = guarded { lastShare = registry.spec(platform).createShare(accountId(), request); clearSelection() }
    fun directLinkFile(file: CloudFileEntry) = runCatching { registry.spec(platform).downloadLink(accountId(), file) }.getOrNull()
    fun previewTarget() = selected().firstOrNull()?.let { file ->
        directLinkFile(file)?.let { CloudPageModel.previewRequest(file, it) }
    }
}
