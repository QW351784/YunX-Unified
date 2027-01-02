/*
 * YunX (云析) - Android stream 1 host screen (tabs for parse/accounts/history/bookmarks).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.android.features.parse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.yunx.android.features.accounts.AccountsScreen
import com.yunx.android.features.bookmarks.BookmarksScreen
import com.yunx.android.features.history.HistoryScreen
import com.yunx.android.features.login.LoginScreen
import com.yunx.core.parse.YunXCoreClient

@Composable
fun YunXHomeScreen(client: YunXCoreClient) {
    var tab by rememberSaveable { mutableStateOf(0) }
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var prefill by remember { mutableStateOf("") }
    val tabs = listOf("解析", "账号", "历史", "收藏")

    if (showLogin) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            LoginScreen(client, onDone = { showLogin = false })
        }
        return
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                tabs.forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
                }
            }
            when (tab) {
                0 -> key(prefill) { ParseScreen(client, initialText = prefill) }
                1 -> AccountsScreen(client, onOpenLogin = { showLogin = true })
                2 -> HistoryScreen(client, onReparse = { link -> prefill = link; tab = 0 })
                else -> BookmarksScreen(client, onReparse = { link -> prefill = link; tab = 0 })
            }
        }
    }
}
