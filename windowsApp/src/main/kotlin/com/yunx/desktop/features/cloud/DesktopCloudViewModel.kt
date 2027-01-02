// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 windowsApp/features/cloud
// 桌面云盘状态机：与 Android CloudDriveViewModel 共用 core/cloud 的导航/能力/设置联动口径。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX-Desktop/.../ui/viewmodel/*CloudViewModel.kt、ui/screens/CloudDriveScreen.kt
package com.yunx.desktop.features.cloud

import com.yunx.core.account.AccountStore
import com.yunx.core.cloud.BatchAction
import com.yunx.core.cloud.CloudBrowserState
import com.yunx.core.cloud.CloudCapabilities
import com.yunx.core.cloud.CloudDisplayPrefs
import com.yunx.core.cloud.CloudException
import com.yunx.core.cloud.CloudFileEntry
import com.yunx.core.cloud.CloudPageModel
import com.yunx.core.cloud.CloudPlatform
import com.yunx.core.cloud.CloudProviderRegistry
import com.yunx.core.cloud.CloudSettingsReader
import com.yunx.core.cloud.DriveListPolicy
import com.yunx.core.cloud.ShareCreateRequest
import com.yunx.core.cloud.ShareInfo

/** 桌面云盘状态机：平台切换/设置联动/批量动作/上传与预览入口。 */
class DesktopCloudViewModel(
    private val registry: CloudProviderRegistry,
    private val settings: CloudSettingsReader,
    private val accountId: () -> String,
    private val accounts: AccountStore? = null,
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

    fun reloadPrefs() {
        update(state.copy(prefs = CloudDisplayPrefs.read(settings)))
    }

    /** 账号库里存在有效凭证即视为已登录；未注入账号库时不做隐藏过滤。 */
    fun loggedIn(platform: CloudPlatform): Boolean =
        accounts?.all(platform.key)?.any { it.hasCredential() } ?: true

    fun visiblePlatforms(): List<CloudPlatform> = DriveListPolicy.visible(
        loggedIn = CloudPlatform.ALL.filter { loggedIn(it) }.toSet(),
        prefs = state.prefs,
    )

    fun open(platform: CloudPlatform) {
        this.platform = platform
        update(CloudBrowserState(platform, prefs = CloudDisplayPrefs.read(settings)))
        refresh()
    }

    fun refresh() = guarded {
        val spec = registry.spec(platform); val id = accountId()
        update(state.copy(files = spec.listFiles(id, state.currentDirId), quota = spec.quota(id)))
    }

    fun enter(file: CloudFileEntry) { update(state.enter(file)); refresh() }
    fun navigateTo(index: Int) { update(state.navigateTo(index)); refresh() }
    fun back() { update(state.back()); refresh() }
    fun toggle(fid: String) = update(state.toggle(fid))
    fun clearSelection() = update(state.clearSelection())
    fun setSort(sort: com.yunx.core.cloud.CloudSort) = update(state.copy(sort = sort))
    fun selected(): List<CloudFileEntry> = state.files.filter { it.fid in state.selection }
    fun actions() = CloudPageModel.actions(state, loggedIn = loggedIn(platform))

    /** 目录选择器读取指定目录下的子目录列表（失败写 lastError 并返回空）。 */
    fun listDirectories(dirId: String): List<CloudFileEntry> = try {
        registry.spec(platform).listFiles(accountId(), dirId).filter { it.isDir }
    } catch (e: Exception) {
        lastError = e.message ?: "读取目录失败"
        emptyList()
    }

    fun createFolder(name: String) = guarded { registry.spec(platform).createFolder(accountId(), state.currentDirId, name); refresh() }
    fun rename(file: CloudFileEntry, name: String) = guarded { registry.spec(platform).rename(accountId(), file, name); clearSelection(); refresh() }
    fun move(toDirId: String) = guarded {
        val check = state.checkBatch(BatchAction.MOVE, toDirId)
        if (!check.ok) { lastError = check.reason; return@guarded }
        registry.spec(platform).move(accountId(), selected(), check.targetDirId!!); clearSelection(); refresh()
    }
    fun delete() = guarded {
        val check = state.checkBatch(BatchAction.DELETE)
        if (!check.ok) { lastError = check.reason; return@guarded }
        registry.spec(platform).delete(accountId(), selected()); clearSelection(); refresh()
    }
    fun createShare(request: ShareCreateRequest) = guarded {
        val check = state.checkBatch(BatchAction.CREATE_SHARE)
        if (!check.ok) { lastError = check.reason; return@guarded }
        lastShare = registry.spec(platform).createShare(accountId(), request)
        clearSelection()
    }

    fun clearLastShare() { lastShare = null }

    /** 取单个文件直链（失败写入 lastError，便于 UI 提示）。 */
    fun directLinkFile(file: CloudFileEntry): com.yunx.core.api.DirectDownloadLink? = try {
        lastError = null
        registry.spec(platform).downloadLink(accountId(), file)
    } catch (e: Exception) {
        lastError = e.message ?: "获取直链失败"
        null
    }

    fun previewTarget() = selected().firstOrNull()?.let { file ->
        directLinkFile(file)?.let { CloudPageModel.previewRequest(file, it) }
    }

    fun currentDirLabel(): String = state.path.lastOrNull()?.name ?: "根目录"
    fun rootDirId(): String = CloudCapabilities.of(platform).rootFid
}
