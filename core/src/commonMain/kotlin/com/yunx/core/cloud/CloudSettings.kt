// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 与 AI-5 settings 的联动端口：只按冻结契约键名读值，不碰 AI-5 独占目录。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: docs/公共接口契约与工程结构.md §1.3 (core/api/Settings.kt 网盘键名冻结表)
// references/yunx_flutter/lib/data/settings/app_settings.dart (缩略图/多行/隐藏未登录/排序/完成后打开文件夹)
package com.yunx.core.cloud

/** 冻结契约里的网盘相关设置键名；AI-5 的 SettingsStore 用同样的字符串。 */
object CloudSettingKeys {
    const val CLOUD_THUMBNAILS = "cloudThumbnails"
    const val FILE_NAME_MULTI_LINE = "fileNameMultiLine"
    const val HIDE_UNLOGGED_DRIVES = "hideUnloggedDrives"
    const val DRIVE_ORDER = "driveOrder"
    const val OPEN_FOLDER_AFTER_DOWNLOAD = "openFolderAfterDownload"
    const val CLIPBOARD_SUGGEST_ENABLED = "clipboardSuggestEnabled"
    const val APP_ICON_VARIANT = "appIconVariant"
    const val DYNAMIC_COLOR_ENABLED = "dynamicColorEnabled"
    const val NOTIFICATION_SHOW_SPEED = "notificationShowSpeed"
    const val KEEP_DOWNLOAD_WHEN_LOCKED = "keepDownloadWhenLocked"
}

/**
 * 由主 AI 用 AI-5 `SettingsStore` 适配注入；默认实现保证两端语义一致且可单测。
 * 只读，不写设置（写操作归设置页 schema）。
 */
interface CloudSettingsReader {
    fun getBoolean(key: String, default: Boolean): Boolean
    fun getString(key: String, default: String): String
}

object DefaultCloudSettings : CloudSettingsReader {
    override fun getBoolean(key: String, default: Boolean): Boolean = default
    override fun getString(key: String, default: String): String = default
}

/** 网盘页一次性读出的展示偏好，避免每个 Cell 反复读存储。 */
data class CloudDisplayPrefs(
    val thumbnails: Boolean = true,
    val multiLineName: Boolean = false,
    val hideUnlogged: Boolean = false,
    val driveOrder: String = "",
    val openFolderAfterDownload: Boolean = false,
) {
    companion object {
        fun read(reader: CloudSettingsReader): CloudDisplayPrefs = CloudDisplayPrefs(
            thumbnails = reader.getBoolean(CloudSettingKeys.CLOUD_THUMBNAILS, true),
            multiLineName = reader.getBoolean(CloudSettingKeys.FILE_NAME_MULTI_LINE, false),
            hideUnlogged = reader.getBoolean(CloudSettingKeys.HIDE_UNLOGGED_DRIVES, false),
            driveOrder = reader.getString(CloudSettingKeys.DRIVE_ORDER, ""),
            openFolderAfterDownload = reader.getBoolean(CloudSettingKeys.OPEN_FOLDER_AFTER_DOWNLOAD, false),
        )
    }
}

/** 网盘排序：用户自定义顺序优先，未知平台按默认顺序补齐（不丢平台）。 */
object DriveOrder {
    val DEFAULT: List<CloudPlatform> = CloudPlatform.ALL

    /** driveOrder 是逗号分隔的 platform key；脏值/重复值被剔除，缺失平台按默认顺序追加。 */
    fun parse(raw: String): List<CloudPlatform> {
        val picked = raw.split(',').mapNotNull { CloudPlatform.fromKey(it.trim()) }.distinct()
        return picked + DEFAULT.filterNot { it in picked }
    }

    fun serialize(order: List<CloudPlatform>): String = order.joinToString(",") { it.key }
}
