// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/features/upload
// Android SAF 多选文件：OpenMultipleDocuments + OpenableColumns 元数据，不缓存字节。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/upload/UploadSource.kt、UploadRunner.kt
// references/yunx_flutter/lib/data/upload/upload_picker.dart
package com.yunx.android.features.upload

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import com.yunx.core.upload.AndroidUploadSource
import com.yunx.core.upload.UploadSource

/** 返回平台 UploadSource 列表；读不出大小的文件被跳过并计数，由 UI 提示。 */
@Composable
fun rememberUploadPicker(
    resolver: ContentResolver,
    onPicked: (List<UploadSource>, Int) -> Unit,
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        val sources = mutableListOf<UploadSource>()
        var skipped = 0
        uris.forEach { uri ->
            val source = AndroidUploadSource.resolve(resolver, uri)
            if (source == null) skipped++ else sources.add(source)
        }
        onPicked(sources, skipped)
    }
    return { launcher.launch(arrayOf("*/*")) }
}

/** SAF 持久化读权限：分块上传可能跨页面/重启，需要 takePersistableUriPermission。 */
fun persistReadPermission(resolver: ContentResolver, uri: Uri) {
    runCatching {
        resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
