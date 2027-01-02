// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows 桌面端 支持开发者页
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../ui/screens/SupportScreen.kt、references/yunx_flutter/lib/features/support/ *
package com.yunx.desktop.features.support

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunx.core.settings.YunXServices

@Composable
fun SupportScreen(services: YunXServices) {
    val developers = services.support.developers()
    Column {
        Text(services.strings["support_developers_title"], Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn {
            items(developers) { dev ->
                Column(Modifier.padding(16.dp)) {
                    Text(dev.name, style = MaterialTheme.typography.titleMedium)
                    Text(dev.role, style = MaterialTheme.typography.bodySmall)
                    Text(dev.bio, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Button({ services.support.saveDonateQr(ByteArray(0), services.repository.storageDownloadDir) }, Modifier.padding(16.dp)) {
            Text(services.strings["support_save_qr"])
        }
    }
}
