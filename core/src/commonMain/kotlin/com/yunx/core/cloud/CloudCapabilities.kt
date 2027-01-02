// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 10 平台 × 11 项能力矩阵：逐字对齐 Flutter DriveProvider 的 getter 取值，不支持项给明确原因。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/data/cloud/drive_provider.dart + 10 个 *_drive_provider.dart
// docs/公共接口契约与工程结构.md §1.3 (CloudCapabilities 冻结字段)
package com.yunx.core.cloud

/** 提取码规则，与 Flutter SharePasscodeMode / 冻结契约 SharePasscodeMode 一一对应。 */
enum class PasscodeMode { OPTIONAL, REQUIRED, REQUIRED_OR_AUTO, SERVER_GENERATED }

/** 有效期档位：UI 中性码，具体平台值由实现层转换。 */
data class ExpireOption(val label: String, val value: Int)

/** 11 项契约能力（Flutter DriveProvider 的 11 个能力 getter/字段）。 */
enum class CloudCapability {
    GUEST_BROWSE, GUEST_DOWNLOAD, CLOUD, SHARE_CREATE, SHARE_SAVE, UPLOAD,
    QUOTA, ROOT_FID, FOLDER_ID, EXPIRE_OPTIONS, PASSCODE_MODE,
}

/** 验收用的功能动作矩阵（差异清单 §3.3 第 25–32 项展开）。 */
enum class CloudAction {
    BROWSE, PATH_QUOTA, THUMBNAIL, CREATE_FOLDER, RENAME, MOVE, DELETE, BATCH,
    SHARE_CREATE, SHARE_SAVE, UPLOAD, DIRECT_LINK, PREVIEW,
}

/** 一个能力格的判定结果；detail 承载 rootFid / 档位 / 提取码模式等参数化差异。 */
data class CapabilityCell(val supported: Boolean, val reason: String? = null, val detail: String = "")

val DEFAULT_EXPIRE_OPTIONS = listOf(
    ExpireOption("永久", 1), ExpireOption("1 天", 2), ExpireOption("7 天", 3), ExpireOption("30 天", 4),
)
val PAN115_EXPIRE_OPTIONS = listOf(
    ExpireOption("长期", 101), ExpireOption("1 天", 102), ExpireOption("3 天", 103),
    ExpireOption("7 天", 104), ExpireOption("15 天", 105),
)
const val LANZOU_SHARE_SAVE_REASON = "蓝奏分享暂不支持直接转存，请下载后上传"

/** 单个平台的能力声明；rootFid / folderIdMode / expireOptions / passcodeMode 全部参数化。 */
data class CloudCapabilitySet(
    val platform: CloudPlatform,
    val guestBrowse: Boolean = true,
    val guestDownload: Boolean = false,
    val cloud: Boolean = true,
    val shareCreate: Boolean = false,
    val shareSave: Boolean = false,
    val upload: Boolean = false,
    val quota: Boolean = true,
    val rootFid: String = "0",
    val folderIdMode: FolderIdMode = FolderIdMode.FID,
    val expireOptions: List<ExpireOption> = DEFAULT_EXPIRE_OPTIONS,
    val passcodeMode: PasscodeMode = PasscodeMode.OPTIONAL,
    val uploadUnsupportedReason: String? = null,
    val shareSaveUnsupportedReason: String? = null,
) {
    fun cell(capability: CloudCapability): CapabilityCell = when (capability) {
        CloudCapability.GUEST_BROWSE -> CapabilityCell(guestBrowse, if (guestBrowse) null else "该平台需登录后浏览")
        CloudCapability.GUEST_DOWNLOAD -> CapabilityCell(guestDownload, if (guestDownload) null else "该平台分享取链需要登录态或先转存")
        CloudCapability.CLOUD -> CapabilityCell(cloud, if (cloud) null else "该平台暂不支持个人网盘")
        CloudCapability.SHARE_CREATE -> CapabilityCell(shareCreate, if (shareCreate) null else "该平台暂不支持创建分享")
        CloudCapability.SHARE_SAVE -> CapabilityCell(shareSave, shareSaveUnsupportedReason ?: if (shareSave) null else "该平台暂不支持转存")
        CloudCapability.UPLOAD -> CapabilityCell(upload, uploadUnsupportedReason ?: if (upload) null else "该平台暂不支持上传")
        CloudCapability.QUOTA -> CapabilityCell(quota, if (quota) null else "该平台不提供配额接口", "仅 getQuota 返回 null 时隐藏")
        CloudCapability.ROOT_FID -> CapabilityCell(true, null, rootFid)
        CloudCapability.FOLDER_ID -> CapabilityCell(true, null, folderIdMode.name)
        CloudCapability.EXPIRE_OPTIONS -> CapabilityCell(expireOptions.isNotEmpty(), null, expireOptions.joinToString(",") { "${it.label}=${it.value}" })
        CloudCapability.PASSCODE_MODE -> CapabilityCell(true, null, passcodeMode.name)
    }

    /** 动作可用性：不支持时给出用户能看懂的原因，不抛异常。 */
    fun action(action: CloudAction): CapabilityCell = when (action) {
        CloudAction.BROWSE, CloudAction.PATH_QUOTA, CloudAction.DIRECT_LINK -> CapabilityCell(cloud, if (cloud) null else "该平台暂不支持个人网盘")
        CloudAction.THUMBNAIL, CloudAction.PREVIEW -> CapabilityCell(cloud, if (cloud) null else "该平台暂不支持个人网盘", "由设置项 cloudThumbnails 控制显示")
        CloudAction.CREATE_FOLDER, CloudAction.RENAME, CloudAction.MOVE, CloudAction.DELETE, CloudAction.BATCH -> CapabilityCell(cloud, if (cloud) null else "该平台暂不支持个人网盘")
        CloudAction.SHARE_CREATE -> CapabilityCell(shareCreate, if (shareCreate) null else "该平台暂不支持创建分享")
        CloudAction.SHARE_SAVE -> CapabilityCell(shareSave, shareSaveUnsupportedReason ?: if (shareSave) null else "该平台暂不支持转存")
        CloudAction.UPLOAD -> CapabilityCell(upload, uploadUnsupportedReason ?: if (upload) null else "该平台暂不支持上传")
    }

    /** 进目录时使用的目录标识：百度用 fidToken 绝对路径，其余用 fid。 */
    fun folderId(file: CloudFileEntry): String = when (folderIdMode) {
        FolderIdMode.FID -> file.fid
        FolderIdMode.FID_TOKEN -> file.fidToken ?: file.fid
        FolderIdMode.PATH -> file.fidToken ?: rootFid
    }

    /** 把空/“0”目录归一到该平台的根目录（迅雷、光鸭、百度有特殊口径）。 */
    fun normalizeDir(dirId: String?): String {
        if (dirId.isNullOrBlank()) return rootFid
        return when (platform) {
            CloudPlatform.BAIDU, CloudPlatform.C139 -> if (dirId == "0") "/" else dirId
            else -> dirId
        }
    }
}

enum class FolderIdMode { FID, FID_TOKEN, PATH }

/**
 * 10 平台能力矩阵唯一事实来源。两端 UI、CloudProvider 实现、单测都从这里取，
 * 不允许在页面里硬编码「某某平台支持上传」。
 */
object CloudCapabilities {
    private val sets: Map<CloudPlatform, CloudCapabilitySet> = linkedMapOf(
        CloudPlatform.QUARK to CloudCapabilitySet(CloudPlatform.QUARK, guestDownload = true, shareCreate = true, shareSave = true, upload = true),
        CloudPlatform.UC to CloudCapabilitySet(CloudPlatform.UC, guestDownload = true, shareCreate = true, shareSave = true, upload = true),
        CloudPlatform.XUNLEI to CloudCapabilitySet(
            CloudPlatform.XUNLEI, shareCreate = true, shareSave = true, upload = true,
            rootFid = "", passcodeMode = PasscodeMode.REQUIRED_OR_AUTO,
        ),
        CloudPlatform.BAIDU to CloudCapabilitySet(
            CloudPlatform.BAIDU, shareCreate = true, shareSave = true, upload = true,
            rootFid = "/", folderIdMode = FolderIdMode.FID_TOKEN, passcodeMode = PasscodeMode.REQUIRED,
        ),
        CloudPlatform.C139 to CloudCapabilitySet(
            CloudPlatform.C139, shareCreate = true, shareSave = true, upload = true,
            rootFid = "/", passcodeMode = PasscodeMode.SERVER_GENERATED,
        ),
        CloudPlatform.PAN123 to CloudCapabilitySet(CloudPlatform.PAN123, shareCreate = true, shareSave = true, upload = true),
        CloudPlatform.PAN115 to CloudCapabilitySet(
            CloudPlatform.PAN115, guestDownload = true, shareCreate = true, shareSave = true, upload = true,
            expireOptions = PAN115_EXPIRE_OPTIONS, passcodeMode = PasscodeMode.SERVER_GENERATED,
        ),
        CloudPlatform.GUANGYA to CloudCapabilitySet(CloudPlatform.GUANGYA, guestDownload = true, shareCreate = true, shareSave = true, upload = true, rootFid = ""),
        CloudPlatform.LANZOU to CloudCapabilitySet(
            CloudPlatform.LANZOU, guestDownload = true, shareCreate = true, upload = true,
            rootFid = "-1", shareSaveUnsupportedReason = LANZOU_SHARE_SAVE_REASON,
        ),
        CloudPlatform.ILANZOU to CloudCapabilitySet(CloudPlatform.ILANZOU, guestDownload = true, shareSave = true, upload = true),
    )

    fun of(platform: CloudPlatform): CloudCapabilitySet = sets.getValue(platform)
    fun of(key: String): CloudCapabilitySet? = CloudPlatform.fromKey(key)?.let(::of)
    fun all(): List<CloudCapabilitySet> = sets.values.toList()
    fun platforms(): Set<CloudPlatform> = sets.keys

    fun supports(platform: CloudPlatform, capability: CloudCapability): Boolean = of(platform).cell(capability).supported
    fun supportsAction(platform: CloudPlatform, action: CloudAction): Boolean = of(platform).action(action).supported
    fun reason(platform: CloudPlatform, action: CloudAction): String? = of(platform).action(action).reason

    /** 转成冻结契约 api 的 CloudCapabilities（字段逐字对应，不改 api 文件）。 */
    fun toFrozen(platform: CloudPlatform): com.yunx.core.api.CloudCapabilities {
        val s = of(platform)
        return com.yunx.core.api.CloudCapabilities(
            supportsGuestBrowse = s.guestBrowse,
            supportsGuestDownload = s.guestDownload,
            supportsCloud = s.cloud,
            supportsShareCreate = s.shareCreate,
            supportsShareSave = s.shareSave,
            supportsUpload = s.upload,
            uploadUnsupportedReason = s.uploadUnsupportedReason,
            shareSaveUnsupportedReason = s.shareSaveUnsupportedReason,
            rootFid = s.rootFid,
            shareExpireOptions = s.expireOptions.map { com.yunx.core.api.ShareExpireOption(it.label, it.value) },
            sharePasscodeMode = when (s.passcodeMode) {
                PasscodeMode.OPTIONAL -> com.yunx.core.api.SharePasscodeMode.optional
                PasscodeMode.REQUIRED -> com.yunx.core.api.SharePasscodeMode.required
                PasscodeMode.REQUIRED_OR_AUTO -> com.yunx.core.api.SharePasscodeMode.requiredOrAuto
                PasscodeMode.SERVER_GENERATED -> com.yunx.core.api.SharePasscodeMode.serverGenerated
            },
        )
    }

    /** 验收报告：10 平台每项能力都要么通过、要么带原因。 */
    fun audit(): List<String> = sets.flatMap { (platform, set) ->
        CloudCapability.entries.mapNotNull { cap ->
            val cell = set.cell(cap)
            if (cell.supported || cell.reason != null) null else "${platform.key}.${cap.name}: 不支持且缺少原因"
        }
    }
}
