// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/features/preview
// 真实 MIME 打开 / 系统分享 / 完成后打开文件夹；资源宿主与权限由 platform/android 提供。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../ui/preview/PreviewLauncher.kt、util/DeepLinks.kt
package com.yunx.android.features.preview

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.yunx.core.cloud.AndroidCloudHost
import com.yunx.core.cloud.CloudFileEntry
import java.io.File

object PreviewLauncher {
    /** 用文件真实 MIME 打开，避免 apk/图片被当成二进制流。 */
    fun openWithMime(context: Context, file: File, entry: CloudFileEntry, authority: String): Boolean = runCatching {
        val uri: Uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, AndroidCloudHost.mimeForOpen(entry))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "打开方式").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun shareText(context: Context, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        context.startActivity(Intent.createChooser(intent, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
