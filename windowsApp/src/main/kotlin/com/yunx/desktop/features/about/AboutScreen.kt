// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows 桌面端 关于页
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../ui/screens/AboutScreen.kt、references/yunx_flutter/lib/features/settings/about_page.dart
package com.yunx.desktop.features.about

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.settings.YunXServices
import com.yunx.core.support.AboutAction
import com.yunx.core.support.AboutInfo

/** 长按版本号进入开发调试（诊断模式 / 下载调试 / 日志导出）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AboutScreen(services: YunXServices, onDeveloperDebug: () -> Unit = {}) {
    val info = AboutInfo(version = services.appVersion, platform = "Windows")
    LazyColumn {
        item {
            Column(Modifier.combinedClickable(onLongClick = onDeveloperDebug) {}.padding(16.dp)) {
                Text(info.appName, style = MaterialTheme.typography.headlineMedium)
                Text(services.strings.get("about_version", info.version))
                Text(services.strings["about_long_press_hint"], style = MaterialTheme.typography.bodySmall)
            }
        }
        item { Text(services.strings["about_upstream"], Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium) }
        items(info.upstream) { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        item { Text(services.strings["about_supported_platforms"], Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium) }
        items(info.supportedPlatforms + info.supportedVideoPlatforms) { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) }
        items(AboutAction.values().toList()) { action -> Text(services.strings[action.labelKey], Modifier.padding(16.dp)) }
    }
}
