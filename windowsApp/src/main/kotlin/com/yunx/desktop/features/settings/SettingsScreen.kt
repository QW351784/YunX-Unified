// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows 桌面端 设置主页与二级页
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../ui/screens/{SettingsScreen,DownloadSettingsScreen,NetworkUpdateScreen,StorageDirectoryScreen}.kt
// references/yunx_flutter/lib/features/settings/ *（语义对照）
// 说明: 引擎管理/Tracker/实验性/下载调试页归 AI-4，这里只提供路由入口（onExternalRoute），不改其目录。
package com.yunx.desktop.features.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.desktop.features.about.AboutScreen
import com.yunx.desktop.features.announcements.AnnouncementListScreen
import com.yunx.desktop.features.onboarding.OnboardingScreen
import com.yunx.desktop.features.support.SupportScreen
import com.yunx.desktop.features.theme.LanguageScreen
import com.yunx.desktop.features.theme.ThemeScreen
import com.yunx.core.settings.SettingsPageModel
import com.yunx.core.settings.SettingsRoute
import com.yunx.core.settings.YunXServices

/** 外部路由（AI-1/3/4 的页面）由宿主 NavHost 处理；本文件不引用别人的类。 */
fun interface ExternalRouteHandler { fun open(route: String) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    services: YunXServices,
    onExternalRoute: ExternalRouteHandler,
    isWindows: Boolean = true,
    onClose: () -> Unit = {},
) {
    var route by remember { mutableStateOf(SettingsRoute.HOME) }
    var askReset by remember { mutableStateOf(false) }
    val model = services.pageModel
    val strings = services.strings

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(strings[route.labelKey]) },
                navigationIcon = { if (route != SettingsRoute.HOME) IconButton({ route = SettingsRoute.HOME }) { Text("←") } },
                actions = {
                    if (route != SettingsRoute.HOME) TextButton({ askReset = true }) { Text(strings["settings_reset_defaults"]) }
                },
            )
        },
    ) { padding ->
        when (route) {
            SettingsRoute.HOME -> HomeList(model, isWindows, onSelect = { selected ->
                when (selected) {
                    SettingsRoute.ENGINES, SettingsRoute.EXPERIMENTAL, SettingsRoute.DEBUG, SettingsRoute.THREADS ->
                        onExternalRoute.open(selected.name)
                    else -> route = selected
                }
            }, strings = { key -> strings[key] }, onClose = onClose)
            SettingsRoute.ABOUT -> AboutScreen(services)
            SettingsRoute.SUPPORT -> SupportScreen(services)
            SettingsRoute.ANNOUNCEMENTS -> AnnouncementListScreen(services)
            SettingsRoute.ONBOARDING -> OnboardingScreen(services, onFinish = { route = SettingsRoute.HOME })
            SettingsRoute.LANGUAGE -> LanguageScreen(services)
            SettingsRoute.THEME -> ThemeScreen(services)
            SettingsRoute.LOGS, SettingsRoute.DIAGNOSTICS -> LogDiagnosticsScreen(services)
            SettingsRoute.AUTH_BACKUP -> AuthBackupScreen(services)
            else -> SettingsGroupPage(route, model, strings = { key -> strings[key] })
        }
        if (askReset) {
            ConfirmDialog(strings["settings_reset_defaults"], strings["settings_confirm_body"],
                onConfirm = { model.reset(route); askReset = false }, onDismiss = { askReset = false })
        }
    }
}

@Composable
private fun HomeList(
    model: SettingsPageModel,
    isWindows: Boolean,
    onSelect: (SettingsRoute) -> Unit,
    strings: (String) -> String,
    onClose: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(model.routes(isWindows).filter { it != SettingsRoute.HOME }) { route ->
            Column(Modifier.fillMaxWidth().clickable { onSelect(route) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(strings(route.labelKey), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** 通用二级页：条目全部由 common schema 驱动，两端渲染口径一致。 */
@Composable
fun SettingsGroupPage(route: SettingsRoute, model: SettingsPageModel, strings: (String) -> String) {
    val items = model.items(route)
    LazyColumn(Modifier.fillMaxSize()) {
        item { SectionHeader(strings(route.labelKey)) }
        if (items.isEmpty()) item { Text(strings("settings_confirm_body"), Modifier.padding(16.dp)) }
        items(items) { item -> SettingRow(item, model) }
    }
}
