// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 来源：references/YunX-Desktop@04bdd5c DownloadScreen.kt「右侧常驻滚动条」口径 —— AI-2 统一工程组件化。
package com.yunx.desktop.features.desktop.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 常驻滚动条（桌面壳统一滚动条口径）：
 * 不自动隐藏，列表/设置页内容超出时始终可见，可拖动定位当前位置（滚轮照常可用）。
 * 与 Compose 默认滚动条不同，它不会随鼠标移出而淡出，便于长列表（下载任务、解析历史）定位。
 */
@Composable
fun PermanentVerticalScrollbar(
    state: ScrollState,
    modifier: Modifier = Modifier,
    reverseLayout: Boolean = false
) {
    VerticalScrollbar(
        adapter = rememberScrollbarAdapter(state),
        modifier = modifier,
        reverseLayout = reverseLayout
    )
}
