// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 把同步 CloudProviderSpec 适配成冻结契约 api/CloudProvider 的 suspend 签名（不修改 api/**）。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: docs/公共接口契约与工程结构.md §1.3 (core/api/CloudProvider.kt 冻结签名)
// docs/YunX-Unified分工说明.md §4.1 (api/** 归主 AI 冻结，AI-3 只交 cloud/**、upload/**)
package com.yunx.core.cloud

/** 冻结模型 ↔ 云盘包内部模型；字段名已登记到 CONTRACT_CHANGES.md 供主 AI 对齐。 */
object CloudModelBridge {
    fun toEntry(file: com.yunx.core.api.CloudFile) = CloudFileEntry(
        fid = file.fid, name = file.name, size = file.size, isDir = file.isDir,
        mime = file.mime, thumbnailUrl = file.thumbnailUrl, fidToken = file.fidToken,
        createdAt = file.createdAt, parentFid = file.parentFid,
    )
    fun fromEntry(file: CloudFileEntry) = com.yunx.core.api.CloudFile(
        fid = file.fid, name = file.name, size = file.size, isDir = file.isDir,
        mime = file.mime, thumbnailUrl = file.thumbnailUrl, fidToken = file.fidToken,
        createdAt = file.createdAt, parentFid = file.parentFid,
    )
    fun toRef(share: com.yunx.core.api.ShareRef) = ShareRef(share.platform, share.shareId, share.passcode)
    fun toShareFile(file: com.yunx.core.api.ShareFile) =
        ShareFileEntry(file.fid, file.name, file.size, file.isDir, file.fidToken)
    fun fromShareInfo(info: ShareInfo) = com.yunx.core.api.ShareInfo(
        info.url, info.passcode, info.expireType, info.title, info.fileCount,
    )
    fun fromQuota(quota: QuotaStatus?) = quota?.let { com.yunx.core.api.QuotaInfo(it.usedBytes, it.totalBytes) }
    /** 契约值对象不含字节流；真实上传必须由宿主注入带读流能力的 UploadSource。 */
    fun toUploadSource(source: com.yunx.core.api.UploadSource): com.yunx.core.upload.UploadSource =
        object : com.yunx.core.upload.UploadSource {
            override val uri = source.uri
            override val name = source.name
            override val size = source.size
            override val mimeType = source.mimeType
            override fun readRange(start: Long, length: Int): ByteArray =
                throw CloudException("冻结契约 UploadSource 不含字节流，请走 CloudProviderSpec.upload 注入平台 UploadSource")
        }
    fun fromUploadResult(result: com.yunx.core.upload.UploadResult) =
        com.yunx.core.api.UploadResult(result.success, result.fileId, result.error)
}

/**
 * 冻结契约实现入口：主 AI 合并后把 CloudProviderAdapter(spec) 注册进 DI 即可，
 * AI-1 只通过 api/CloudProvider 调用，AI-4 只消费 DirectDownloadLink。
 *
 * 注意：api 的 UploadSource 是值对象，无法承载 SAF 的按需开流；真实上传走
 * CloudProviderSpec.upload(accountId, parentId, com.yunx.core.upload.UploadSource)，
 * 契约适配层的 uploadFile 仅用于小文件/兼容调用，见 CONTRACT_CHANGES.md。
 */
class CloudProviderAdapter(private val spec: CloudProviderSpec) : com.yunx.core.api.CloudProvider {
    override val platform: String get() = spec.platform.key
    override val capabilities: com.yunx.core.api.CloudCapabilities get() = CloudCapabilities.toFrozen(spec.platform)

    override suspend fun listCloudFiles(accountId: String, dirFid: String): List<com.yunx.core.api.CloudFile> =
        spec.listFiles(accountId, dirFid).map(CloudModelBridge::fromEntry)

    override suspend fun getCloudDownloadLink(accountId: String, file: com.yunx.core.api.CloudFile) =
        spec.downloadLink(accountId, CloudModelBridge.toEntry(file))

    override suspend fun createFolder(accountId: String, parentFid: String, name: String) =
        spec.createFolder(accountId, parentFid, name)

    override suspend fun renameFile(accountId: String, file: com.yunx.core.api.CloudFile, newName: String) =
        spec.rename(accountId, CloudModelBridge.toEntry(file), newName)

    override suspend fun moveFiles(accountId: String, files: List<com.yunx.core.api.CloudFile>, toDirFid: String) =
        spec.move(accountId, files.map(CloudModelBridge::toEntry), toDirFid)

    override suspend fun deleteFiles(accountId: String, files: List<com.yunx.core.api.CloudFile>) =
        spec.delete(accountId, files.map(CloudModelBridge::toEntry))

    override suspend fun uploadFile(
        accountId: String, parentFid: String, source: com.yunx.core.api.UploadSource, progress: (Long, Long) -> Unit,
    ): com.yunx.core.api.UploadResult {
        progress(0, source.size)
        val result = spec.upload(accountId, parentFid, CloudModelBridge.toUploadSource(source))
        progress(source.size, source.size)
        return CloudModelBridge.fromUploadResult(result)
    }

    override suspend fun saveShareFile(
        accountId: String, share: com.yunx.core.api.ShareRef, file: com.yunx.core.api.ShareFile, toDirFid: String,
    ) = spec.saveShare(accountId, CloudModelBridge.toRef(share), CloudModelBridge.toShareFile(file), toDirFid)

    override suspend fun createShare(
        accountId: String, files: List<com.yunx.core.api.CloudFile>, title: String,
        withPassword: Boolean, passcode: String, expireType: Int,
    ): com.yunx.core.api.ShareInfo = CloudModelBridge.fromShareInfo(
        spec.createShare(accountId, ShareCreateRequest(files.map(CloudModelBridge::toEntry), title, withPassword, passcode, expireType))
    )

    override suspend fun getQuota(accountId: String) = CloudModelBridge.fromQuota(spec.quota(accountId))
}
