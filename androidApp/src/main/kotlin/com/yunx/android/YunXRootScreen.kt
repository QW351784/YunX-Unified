// YunX-Unified (云析) · AGPL-3.0-or-later
// Android 总入口：AI-1 解析/账号/历史/收藏 + AI-3 网盘/上传 + AI-5 设置。
// Copyright (C) 2026 CYQawa, YunX contributors
package com.yunx.android

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.yunx.android.features.download.YunXDownloadScreen
import com.yunx.android.features.drive.CloudDriveScreen
import com.yunx.android.features.drive.CloudDriveViewModel
import com.yunx.android.features.parse.YunXHomeScreen
import com.yunx.android.features.settings.SettingsScreen
import com.yunx.android.features.upload.UploadScreen
import com.yunx.core.cloud.CloudPlatform
import com.yunx.core.cloud.CloudProviderFactory
import com.yunx.core.cloud.CloudSettingsReader
import com.yunx.core.parse.YunXCoreClient
import com.yunx.core.settings.YunXServices

@Composable
fun YunXRootScreen(client: YunXCoreClient, services: YunXServices) {
    var rootTab by rememberSaveable { mutableStateOf(0) }
    val registry = remember { CloudProviderFactory.registry(client.accountStore) }
    val cloudSettings = remember {
        object : CloudSettingsReader {
            override fun getBoolean(key: String, default: Boolean): Boolean {
                val raw = services.settings.get(key)
                return raw.ifEmpty { default.toString() }.toBooleanStrictOrNull() ?: default
            }
            override fun getString(key: String, default: String): String =
                services.settings.get(key).ifEmpty { default }
        }
    }
    val cloudVm = remember { CloudDriveViewModel(registry, cloudSettings, { "default" }) }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(selectedTabIndex = rootTab) {
                listOf("解析", "网盘", "上传", "下载", "设置").forEachIndexed { index, title ->
                    Tab(selected = rootTab == index, onClick = { rootTab = index }, text = { Text(title) })
                }
            }
            when (rootTab) {
                0 -> YunXHomeScreen(client)
                1 -> CloudDriveScreen(vm = cloudVm)
                2 -> UploadScreen(registry = registry, platform = CloudPlatform.QUARK, accountId = "default")
                3 -> YunXDownloadScreen()
                else -> SettingsScreen(services = services, onExternalRoute = {})
            }
        }
    }
}
