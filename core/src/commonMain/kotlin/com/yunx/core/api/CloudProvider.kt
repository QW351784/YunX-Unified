// YunX-Unified (云析) · AGPL-3.0-or-later
// 冻结公共契约 v0.1：个人网盘（AI-3 实现，AI-1/4 消费）
// 字段按 docs/公共接口契约与工程结构.md §1.3 与 AI-3 CONTRACT_CHANGES.md 建议模型落地。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
package com.yunx.core.api

/** 分享提取码规则：可选 / 必填 4 位 / 必填可留空由服务端生成 / 服务端生成不展示输入框。 */
enum class SharePasscodeMode { optional, required, requiredOrAuto, serverGenerated }

data class ShareExpireOption(val label: String, val value: Int)

val defaultShareExpireOptions: List<ShareExpireOption> = listOf(
    ShareExpireOption("1 天", 1),
    ShareExpireOption("7 天", 2),
    ShareExpireOption("30 天", 3),
    ShareExpireOption("永久", 4),
)

data class CloudCapabilities(
    val supportsGuestBrowse: Boolean = false,
    val supportsGuestDownload: Boolean = false,
    val supportsCloud: Boolean = false,
    val supportsShareCreate: Boolean = false,
    val supportsShareSave: Boolean = false,
    val supportsUpload: Boolean = false,
    val uploadUnsupportedReason: String? = null,
    val shareSaveUnsupportedReason: String? = null,
    val rootFid: String = "0",
    val shareExpireOptions: List<ShareExpireOption> = defaultShareExpireOptions,
    val sharePasscodeMode: SharePasscodeMode = SharePasscodeMode.optional,
)

data class CloudFile(
    val fid: String,
    val name: String,
    val size: Long = 0,
    val isDir: Boolean = false,
    val mime: String? = null,
    val thumbnailUrl: String? = null,
    val fidToken: String? = null,
    val createdAt: Long = 0,
    val parentFid: String? = null,
)

data class ShareRef(val platform: String, val shareId: String, val passcode: String? = null)

data class ShareFile(
    val fid: String,
    val name: String,
    val size: Long = 0,
    val isDir: Boolean = false,
    val fidToken: String? = null,
)

data class ShareInfo(
    val url: String,
    val passcode: String? = null,
    val expireType: Int = 1,
    val title: String = "",
    val fileCount: Int = 0,
)

data class QuotaInfo(val usedBytes: Long, val totalBytes: Long)

data class UploadSource(val uri: String, val name: String, val size: Long, val mimeType: String)

data class UploadResult(val success: Boolean, val fileId: String? = null, val error: String? = null)

interface CloudProvider {
    val platform: String
    val capabilities: CloudCapabilities
    suspend fun listCloudFiles(accountId: String, dirFid: String): List<CloudFile>
    suspend fun getCloudDownloadLink(accountId: String, file: CloudFile): DirectDownloadLink
    suspend fun createFolder(accountId: String, parentFid: String, name: String)
    suspend fun renameFile(accountId: String, file: CloudFile, newName: String)
    suspend fun moveFiles(accountId: String, files: List<CloudFile>, toDirFid: String)
    suspend fun deleteFiles(accountId: String, files: List<CloudFile>)
    suspend fun uploadFile(accountId: String, parentFid: String, source: UploadSource, progress: (Long, Long) -> Unit): UploadResult
    suspend fun saveShareFile(accountId: String, share: ShareRef, file: ShareFile, toDirFid: String)
    suspend fun createShare(accountId: String, files: List<CloudFile>, title: String, withPassword: Boolean, passcode: String, expireType: Int): ShareInfo
    suspend fun getQuota(accountId: String): QuotaInfo?
}
