// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/features/preview
// 个人网盘文件在线预览：图片用 Coil3、音视频用 Media3、文本走 PreviewTextLoader。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../ui/preview/{MediaPreviewScreen,CloudPreview,PreviewTextLoader}.kt
// references/yunx_flutter/lib/features/player/media_playback_controller.dart (Referer/UA/Cookie 口径)
package com.yunx.android.features.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.cloud.CloudPageModel
import com.yunx.core.cloud.PreviewKind
import com.yunx.core.cloud.PreviewRequest

/** 播放请求头（Referer/UA/Cookie）随 DirectDownloadLink.headers 传入，不写日志。 */
@Composable
fun CloudPreviewScreen(request: PreviewRequest?, onLoad: (PreviewRequest) -> Unit = {}) {
    if (request == null) { Text("该文件类型不支持在线预览"); return }
    Column(Modifier.padding(16.dp)) {
        Text(request.file.name, style = MaterialTheme.typography.titleMedium)
        Text("预览方式：${previewComponent(request.kind)}", style = MaterialTheme.typography.bodySmall)
        ButtonLoad(request, onLoad)
    }
}

@Composable
private fun ButtonLoad(request: PreviewRequest, onLoad: (PreviewRequest) -> Unit) {
    androidx.compose.material3.Button(onClick = { onLoad(request) }) { Text("加载预览") }
}

private fun previewComponent(kind: PreviewKind): String = when (kind) {
    PreviewKind.IMAGE -> "Coil3"
    PreviewKind.TEXT -> "PreviewTextLoader"
    PreviewKind.AUDIO, PreviewKind.VIDEO -> "Media3"
    PreviewKind.UNSUPPORTED -> "无"
}

/** 预览类型判定统一走 core，避免两端一个能看一个不能看。 */
fun canPreview(fileName: String): Boolean =
    CloudPageModel.previewKind(com.yunx.core.cloud.CloudFileEntry("0", fileName)) != PreviewKind.UNSUPPORTED
