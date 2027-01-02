/*
 * YunX (云析) - Android stream 1 accounts screen.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.android.features.accounts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yunx.core.account.AccountRecord
import com.yunx.core.parse.CloudPlatform
import com.yunx.core.parse.VideoSite
import com.yunx.core.parse.YunXCoreClient

/** 平台选项：10 个网盘 + 8 个视频平台（视频账号存为 video:<SITE>）。 */
val LOGIN_PLATFORMS: List<Pair<String, String>> = buildList {
    CloudPlatform.entries.forEach { add(it.key to it.key) }
    VideoSite.entries.forEach { add("video:${it.name}" to "视频:${it.name}") }
}

/** 各平台凭证字段：与 AuthBackupService/ShareResolutionService 约定一致。 */
fun credentialKeyFor(platform: String): String = when {
    platform.startsWith("video:") -> "cookie"
    platform in setOf("xunlei", "pan123", "guangya") -> "accessToken"
    platform == "ilanzou" -> "appToken"
    else -> "cookie"
}

@Composable
fun AccountsScreen(client: YunXCoreClient, onOpenLogin: () -> Unit) {
    var refresh by remember { mutableStateOf(0) }
    var selectedPlatform by remember { mutableStateOf(CloudPlatform.QUARK.key) }
    var nickname by remember { mutableStateOf("") }
    var credential by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val accounts = remember(refresh) { client.accountStore.all() }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("账号管理", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = onOpenLogin) { Text("网页登录 / 导入 Cookie") }
        }
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LOGIN_PLATFORMS.forEach { (value, label) ->
                FilterChip(
                    selected = selectedPlatform == value,
                    onClick = { selectedPlatform = value },
                    label = { Text(label) },
                )
            }
        }
        OutlinedTextField(
            value = nickname, onValueChange = { nickname = it },
            label = { Text("备注/昵称（可选）") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        OutlinedTextField(
            value = credential, onValueChange = { credential = it },
            label = { Text("凭证（${credentialKeyFor(selectedPlatform)}，如 Cookie / accessToken）") },
            modifier = Modifier.fillMaxWidth(), minLines = 2,
        )
        Button(onClick = {
            val value = credential.trim()
            if (value.isBlank()) {
                message = "凭证不能为空"
            } else {
                val baseKey = selectedPlatform
                val id = if (client.accountStore.get(baseKey) == null) baseKey
                else "$baseKey:${System.currentTimeMillis() % 100000}"
                client.accountStore.upsert(
                    AccountRecord(
                        id = id,
                        platform = baseKey,
                        nickname = nickname.trim(),
                        isPrimary = client.accountStore.all(baseKey).isEmpty(),
                        credentials = mapOf(credentialKeyFor(baseKey) to value),
                    )
                )
                credential = ""; nickname = ""; message = "已保存账号（凭证仅存本机私有目录，不写日志）"
                refresh++
            }
        }) { Text("保存账号") }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        Text("已保存账号（${accounts.size}）", fontWeight = FontWeight.Bold)
        if (accounts.isEmpty()) Text("还没有账号，点击上方选择平台后粘贴凭证，或使用网页登录。")
        accounts.forEach { acc ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${acc.platform}${if (acc.isPrimary) " · 主账号" else ""}", fontWeight = FontWeight.Bold)
                    if (acc.nickname.isNotBlank()) Text(acc.nickname)
                    Text("凭证：${if (acc.hasCredential()) "已保存（${acc.credentials.keys.joinToString()}）" else "空"}",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!acc.isPrimary) TextButton(onClick = {
                            client.accountStore.setPrimary(acc.id); refresh++
                        }) { Text("设为主账号") }
                        TextButton(onClick = {
                            client.accountStore.remove(acc.id); refresh++
                        }) { Text("删除") }
                    }
                }
            }
        }
    }
}
