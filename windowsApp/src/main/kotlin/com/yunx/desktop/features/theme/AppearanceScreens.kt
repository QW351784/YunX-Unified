// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows 桌面端 语言 / 主题与外观
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../ui/screens/{LanguageScreen,ThemeScreen}.kt、ui/theme/ThemeController.kt
package com.yunx.desktop.features.theme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.i18n.AppLanguage
import com.yunx.core.settings.YunXServices

/** 切换后立即重组界面，无需重启（与 Android LanguageScreen 一致）。 */
@Composable
fun LanguageScreen(services: YunXServices) {
    val current = services.theme.state().language
    LazyColumn {
        items(AppLanguage.values().toList()) { lang ->
            Row(Modifier.fillMaxWidth().clickable { services.theme.setLanguage(lang) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = lang == current, onClick = null)
                Text(services.strings[lang.displayNameKey], style = MaterialTheme.typography.titleMedium)
                Text("  ${lang.tag}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** 主题色 / 动态取色 / 图标变体 / 深色模式 / 减少动画。 */
@Composable
fun ThemeScreen(services: YunXServices) {
    val state = services.theme.state()
    Column {
        Text(services.strings["settings_theme_mode"], Modifier.padding(16.dp))
        listOf(0, 1, 2).forEach { mode ->
            Row(Modifier.fillMaxWidth().clickable { services.theme.setMode(mode) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = state.mode == mode, onClick = null)
                Text(listOf(services.strings["language_follow_system"], "浅色", "深色")[mode])
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(services.strings["theme_color_dynamic_switch"])
                Text(services.strings["theme_color_dynamic_hint"], style = MaterialTheme.typography.bodySmall)
            }
            Text(services.strings["theme_color_summary_default"], style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(services.strings["settings_app_icon_variant"]) }
            Switch(checked = state.iconVariant == 1, onCheckedChange = { services.theme.setIconVariant(if (it) 1 else 0) })
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(services.strings["settings_reduce_motion"]) }
            Switch(checked = state.reduceMotion, onCheckedChange = services.theme::setReduceMotion)
        }
    }
}
