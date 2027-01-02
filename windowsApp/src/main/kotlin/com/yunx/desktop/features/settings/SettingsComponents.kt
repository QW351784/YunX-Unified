// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows 桌面端 设置页通用组件
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../ui/screens/SettingsScreen.kt、references/yunx_flutter/lib/features/settings/settings_page.dart
// 说明: 只消费 core/settings 的 schema 元数据，两端语义一致；平台专属项由 common 层过滤。
// 桌面端不提供动态取色（Android 专属项）。
package com.yunx.desktop.features.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.settings.SetResult
import com.yunx.core.settings.SettingsItem
import com.yunx.core.settings.SettingsPageModel
import com.yunx.core.settings.SettingType

/** 一条设置项：按 schema 类型自动渲染开关 / 单选 / 数值滑杆 / 文本。 */
@Composable
fun SettingRow(item: SettingsItem, pageModel: SettingsPageModel, onResult: (SetResult) -> Unit = {}) {
    when (item.spec.type) {
        SettingType.BOOLEAN -> SwitchRow(item) { value -> onResult(pageModel.submit(item, value)) }
        SettingType.ENUM -> EnumRow(item) { value -> onResult(pageModel.submit(item, value)) }
        SettingType.INT, SettingType.LONG -> NumberRow(item) { value -> onResult(pageModel.submit(item, value)) }
        SettingType.STRING, SettingType.STRING_LIST, SettingType.STRING_MAP ->
            TextValueRow(item) { value -> onResult(pageModel.submit(item, value)) }
    }
}

@Composable
private fun SwitchRow(item: SettingsItem, onSubmit: (String) -> Unit) {
    var checked by remember(item.spec.key) { mutableStateOf(item.value == "true") }
    var askConfirm by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(item.label, style = MaterialTheme.typography.titleMedium)
            if (item.summary.isNotEmpty()) Text(item.summary, style = MaterialTheme.typography.bodySmall)
            if (item.spec.needsRestart) Text("需重启", style = MaterialTheme.typography.labelSmall)
        }
        Switch(checked = checked, onCheckedChange = { next ->
            if (item.spec.requireConfirmation && next != checked) askConfirm = true
            else { checked = next; onSubmit(next.toString()) }
        })
    }
    if (askConfirm) {
        ConfirmDialog(
            title = "需要确认",
            body = item.label + "（此设置有风险或不建议随意修改）",
            onConfirm = { askConfirm = false; checked = !checked; onSubmit(checked.toString()) },
            onDismiss = { askConfirm = false },
        )
    }
}

@Composable
private fun EnumRow(item: SettingsItem, onSubmit: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var current by remember(item.spec.key) { mutableStateOf(item.value) }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable { expanded = true }) {
        Column(Modifier.padding(12.dp)) {
            Text(item.label, style = MaterialTheme.typography.titleMedium)
            Text(current, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (expanded) {
        AlertDialog(
            onDismissRequest = { expanded = false },
            title = { Text(item.label) },
            text = {
                Column {
                    item.spec.allowed.forEach { option ->
                        Row(Modifier.fillMaxWidth().clickable {
                            current = option; expanded = false; onSubmit(option)
                        }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = option == current, onClick = null)
                            Text(option)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ expanded = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun NumberRow(item: SettingsItem, onSubmit: (String) -> Unit) {
    val min = item.spec.min ?: 0L
    val max = item.spec.max ?: 100L
    var value by remember(item.spec.key) { mutableStateOf(item.value.toFloatOrNull() ?: min.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("${item.label}: ${value.toLong()}")
        if (item.summary.isNotEmpty()) Text(item.summary, style = MaterialTheme.typography.bodySmall)
        Slider(
            value = value.coerceIn(min.toFloat(), max.toFloat()),
            valueRange = min.toFloat()..max.toFloat(),
            onValueChange = { value = it },
            onValueChangeFinished = { onSubmit(value.toLong().toString()) },
        )
    }
}

@Composable
private fun TextValueRow(item: SettingsItem, onSubmit: (String) -> Unit) {
    var text by remember(item.spec.key) { mutableStateOf(item.value) }
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clickable { editing = true }) {
        Text(item.label, style = MaterialTheme.typography.titleMedium)
        Text(text.ifEmpty { "（默认）" }, style = MaterialTheme.typography.bodySmall)
    }
    if (editing) {
        ConfirmDialog(title = item.label, body = "当前值：$text", onConfirm = {
            editing = false; onSubmit(text)
        }, onDismiss = { editing = false })
    }
}

/** 通用二次确认弹窗（C1/C2、忽略 SSL、关闭下载调试、重置默认等共用）。 */
@Composable
fun ConfirmDialog(title: String, body: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onConfirm) { Text("继续") } },
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
    )
}

/** 设置分组标题。 */
@Composable
fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp))
}
