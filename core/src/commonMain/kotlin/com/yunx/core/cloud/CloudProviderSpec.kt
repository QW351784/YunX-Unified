// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// CloudProvider 统一能力接口（Flutter DriveProvider 的 Kotlin 落版）+ 能力守卫抽象实现。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/data/cloud/drive_provider.dart (能力入口)
// docs/公共接口契约与工程结构.md §1.3 (api/CloudProvider.kt 冻结 suspend 签名，由 CloudProviderAdapter 适配)
package com.yunx.core.cloud

import com.yunx.core.upload.UploadResult
import com.yunx.core.upload.UploadSource

/**
 * 个人网盘能力接口（同步版，两端 UI 与单测共用）。
 * 冻结契约是 suspend 版，由 CloudProviderAdapter 做一层适配，避免 commonMain 绑 coroutines。
 */
interface CloudProviderSpec {
    val platform: CloudPlatform
    val capabilities: CloudCapabilitySet

    fun listFiles(accountId: String, dirId: String): List<CloudFileEntry>
    fun downloadLink(accountId: String, file: CloudFileEntry): com.yunx.core.api.DirectDownloadLink
    fun quota(accountId: String): QuotaStatus?
    fun createFolder(accountId: String, parentId: String, name: String)
    fun rename(accountId: String, file: CloudFileEntry, newName: String)
    fun move(accountId: String, files: List<CloudFileEntry>, toDirId: String)
    fun delete(accountId: String, files: List<CloudFileEntry>)
    fun upload(accountId: String, parentId: String, source: UploadSource): UploadResult
    fun saveShare(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String)
    fun createShare(accountId: String, request: ShareCreateRequest): ShareInfo
}

/**
 * 模板实现：所有动作先过能力矩阵与参数守卫，再交给平台 API。
 * 不支持时抛带明确原因的 CloudException，UI 直接显示，不假装成功。
 */
abstract class AbstractCloudProvider(final override val platform: CloudPlatform) : CloudProviderSpec {
    final override val capabilities: CloudCapabilitySet get() = CloudCapabilities.of(platform)

    protected abstract fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry>
    protected abstract fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest
    protected open fun quotaImpl(accountId: String): QuotaStatus? = null
    protected open fun createFolderImpl(accountId: String, parentId: String, name: String) {}
    protected open fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {}
    protected open fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {}
    protected open fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {}
    protected open fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult =
        UploadResult.failure("未接入上传协议")
    protected open fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {}
    protected open fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo? = null

    private fun guard(action: CloudAction) {
        val cell = capabilities.action(action)
        if (!cell.supported) throw CloudException(cell.reason ?: "${platform.label}不支持该操作")
    }

    final override fun listFiles(accountId: String, dirId: String): List<CloudFileEntry> {
        guard(CloudAction.BROWSE)
        return listFilesImpl(accountId, capabilities.normalizeDir(dirId))
    }

    final override fun downloadLink(accountId: String, file: CloudFileEntry): com.yunx.core.api.DirectDownloadLink {
        guard(CloudAction.DIRECT_LINK)
        return CloudDirectLink.build(downloadLinkImpl(accountId, file))
    }

    final override fun quota(accountId: String): QuotaStatus? =
        if (capabilities.quota) quotaImpl(accountId) else null

    final override fun createFolder(accountId: String, parentId: String, name: String) {
        guard(CloudAction.CREATE_FOLDER)
        CloudNames.checkCreate(platform, name).reason?.let { throw CloudException(it) }
        createFolderImpl(accountId, capabilities.normalizeDir(parentId), name)
    }

    final override fun rename(accountId: String, file: CloudFileEntry, newName: String) {
        guard(CloudAction.RENAME)
        CloudNames.checkRename(platform, newName).reason?.let { throw CloudException(it) }
        renameImpl(accountId, file, newName)
    }

    final override fun move(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        guard(CloudAction.MOVE)
        if (files.isEmpty()) throw CloudException("请先选择文件")
        val target = capabilities.normalizeDir(toDirId)
        if (target == files.singleOrNull()?.fid) throw CloudException("目标目录不能是文件自身")
        moveImpl(accountId, files, target)
    }

    final override fun delete(accountId: String, files: List<CloudFileEntry>) {
        guard(CloudAction.DELETE)
        if (files.isEmpty()) throw CloudException("请先选择文件")
        deleteImpl(accountId, files)
    }

    final override fun upload(accountId: String, parentId: String, source: UploadSource): UploadResult {
        guard(CloudAction.UPLOAD)
        return uploadImpl(accountId, capabilities.normalizeDir(parentId), source)
    }

    final override fun saveShare(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        guard(CloudAction.SHARE_SAVE)
        saveShareImpl(accountId, share, file, capabilities.normalizeDir(toDirId))
    }

    final override fun createShare(accountId: String, request: ShareCreateRequest): ShareInfo {
        guard(CloudAction.SHARE_CREATE)
        val plan = SharePolicy.plan(platform, request)
        if (!plan.valid) throw CloudException(plan.reason ?: "创建分享参数不合法")
        return createShareImpl(accountId, request, plan) ?: throw CloudException("该平台未接入创建分享实现")
    }
}
