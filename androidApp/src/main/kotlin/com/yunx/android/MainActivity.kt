/*
 * YunX (云析) - Unified Android shell.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import com.yunx.android.features.parse.YunXAndroidRuntime

/** 骨架入口：当前接入 AI-1 的解析/账号/历史/收藏四个页签，后续由各 owner 扩展。 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = YunXAndroidRuntime(applicationContext)
        val services = YunXAndroidServices.create(applicationContext, runtime.accountStore)
        setContent {
            MaterialTheme {
                val client = remember { runtime.client }
                YunXRootScreen(client, services)
            }
        }
    }
}
