/*
 * YunX (云析) - Android stream 1 web login screen (WebView cookie capture).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.android.features.login

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.yunx.android.features.accounts.LOGIN_PLATFORMS
import com.yunx.android.features.accounts.credentialKeyFor
import com.yunx.core.account.AccountRecord
import com.yunx.core.parse.YunXCoreClient

private fun loginUrlFor(platform: String): String = when (platform) {
    "quark" -> "https://pan.quark.cn/"
    "uc" -> "https://drive.uc.cn/"
    "xunlei" -> "https://pan.xunlei.com/"
    "baidu" -> "https://pan.baidu.com/"
    "c139" -> "https://yun.139.com/"
    "pan123" -> "https://www.123pan.com/"
    "pan115" -> "https://115.com/"
    "guangya" -> "https://www.guangyapan.com/"
    "ilanzou" -> "https://www.ilanzou.com/"
    "lanzou" -> "https://www.lanzou.com/"
    "video:DOUYIN" -> "https://www.douyin.com/"
    "video:XHS" -> "https://www.xiaohongshu.com/"
    "video:KUAISHOU" -> "https://www.kuaishou.com/"
    "video:WEIBO" -> "https://weibo.com/"
    "video:ACFUN" -> "https://www.acfun.cn/"
    "video:BILIBILI" -> "https://passport.bilibili.com/login"
    "video:PIXIV" -> "https://accounts.pixiv.net/login.php"
    "video:WECHAT_MP" -> "https://mp.weixin.qq.com/"
    else -> "https://www.baidu.com/"
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(client: YunXCoreClient, onDone: () -> Unit) {
    var platform by remember { mutableStateOf("quark") }
    var url by remember { mutableStateOf(loginUrlFor("quark")) }
    var requestedUrl by remember { mutableStateOf(loginUrlFor("quark")) }
    var reload by remember { mutableStateOf(0) }
    var nickname by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val targetUrl = loginUrlFor(platform)

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("网页登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LOGIN_PLATFORMS.forEach { (value, label) ->
                FilterChip(
                    selected = platform == value,
                    onClick = {
                        platform = value
                        url = loginUrlFor(value)
                        requestedUrl = url
                        reload++
                        message = null
                    },
                    label = { Text(label) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = url, onValueChange = { url = it },
                label = { Text("登录页地址") }, modifier = Modifier.weight(1f), singleLine = true,
            )
            OutlinedButton(onClick = { url = targetUrl; requestedUrl = targetUrl; reload++ }) { Text("默认地址") }
            OutlinedButton(onClick = { requestedUrl = url; reload++ }) { Text("打开") }
        }
        OutlinedTextField(
            value = nickname, onValueChange = { nickname = it },
            label = { Text("账号备注（可选）") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        // 每次切换平台/地址重建 WebView，避免上一个平台的 Cookie/页面串台
        key(platform, reload) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(420.dp),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        loadUrl(requestedUrl)
                    }
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val cm = CookieManager.getInstance()
                cm.flush()
                val cookie = cm.getCookie(url).orEmpty()
                if (cookie.isBlank()) {
                    message = "当前登录页还没有拿到 Cookie：请先在网页完成登录后再点保存"
                } else {
                    val id = if (client.accountStore.get(platform) == null) platform
                    else "$platform:${System.currentTimeMillis() % 100000}"
                    client.accountStore.upsert(
                        AccountRecord(
                            id = id,
                            platform = platform,
                            nickname = nickname.trim(),
                            isPrimary = client.accountStore.all(platform).isEmpty(),
                            credentials = mapOf(credentialKeyFor(platform) to cookie),
                        )
                    )
                    message = "已保存登录态（Cookie 仅存本机，不写日志）"
                    onDone()
                }
            }) { Text("完成并保存登录态") }
            OutlinedButton(onClick = onDone) { Text("返回") }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
