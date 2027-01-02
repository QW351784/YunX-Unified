// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 个人网盘统一模型：页面与能力接口只认这里的字段，不把 10 套 API 的字段差异漏进两端 UI。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/data/cloud/drive_provider.dart (DriveProvider 能力入口)
// references/YunX/.../data/network/model/ShareModels.kt、ShareExpire.kt
// docs/公共接口契约与工程结构.md §1.3 (CloudProvider 冻结签名)
package com.yunx.core.cloud

/** 10 个个人网盘平台，值即冻结契约里的 platform 字符串。 */
enum class CloudPlatform(val key: String, val label: String) {
    QUARK("quark", "夸克网盘"),
    UC("uc", "UC 网盘"),
    XUNLEI("xunlei", "迅雷网盘"),
    BAIDU("baidu", "百度网盘"),
    C139("c139", "139 云盘"),
    PAN123("pan123", "123 云盘"),
    PAN115("pan115", "115 网盘"),
    GUANGYA("guangya", "光鸭网盘"),
    LANZOU("lanzou", "蓝奏云"),
    ILANZOU("ilanzou", "蓝奏云优享版"),
    ;
    companion object {
        fun fromKey(key: String): CloudPlatform? = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
        val ALL: List<CloudPlatform> get() = entries.toList()
    }
}

/** 个人网盘文件/目录。fidToken 是百度进目录用的绝对路径标记，cloudFolderId 据此决定。 */
data class CloudFileEntry(
    val fid: String,
    val name: String,
    val size: Long = 0L,
    val isDir: Boolean = false,
    val mime: String? = null,
    val thumbnailUrl: String? = null,
    val fidToken: String? = null,
    val createdAt: Long = 0L,
    val parentFid: String? = null,
)

/** 路径导航的一节；dirId 是下一级 listCloudFiles 的参数。 */
data class CloudPathNode(val name: String, val dirId: String)

data class QuotaStatus(val usedBytes: Long, val totalBytes: Long) {
    val fraction: Float get() = if (totalBytes <= 0) 0f else (usedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    fun display(): String = "${format(usedBytes)} / ${format(totalBytes)}"
    private fun format(v: Long): String {
        if (v < 1024) return "$v B"
        val units = listOf("KB", "MB", "GB", "TB")
        var x = v.toDouble()
        var i = -1
        while (x >= 1024 && i < units.lastIndex) { x /= 1024; i++ }
        return "${((x * 10).toLong() / 10.0)} ${units[i]}"
    }
}

/** 分享转存的来源引用（AI-1 解析结果的收敛形态，只带必要字段，不带 cookie/token）。 */
data class ShareRef(val platform: String, val shareId: String, val passcode: String? = null)

/** 分享列表里的文件；与 CloudFileEntry 分开，避免转存时误用个人网盘 fid。 */
data class ShareFileEntry(val fid: String, val name: String, val size: Long = 0L, val isDir: Boolean = false, val fidToken: String? = null)

data class ShareInfo(
    val url: String,
    val passcode: String? = null,
    val expireType: Int = 1,
    val title: String = "",
    val fileCount: Int = 0,
)

/** 能力不支持时统一抛它，UI 直接展示 message，不吞异常也不假装成功。 */
class CloudException(message: String, val capability: CloudCapability? = null) : RuntimeException(message)

/** 与冻结契约 api/Diagnostics.kt 的 DiagModule 取值保持一致，避免引入额外依赖。 */
enum class CloudDiagTag { LIST, LINK, OP, UPLOAD, SHARE, PREVIEW }
