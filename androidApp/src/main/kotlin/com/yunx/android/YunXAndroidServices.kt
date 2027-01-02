// YunX-Unified (云析) · AGPL-3.0-or-later
// Android 端 AI-5 YunXServices 装配（由 MainAgent 合并胶水提供）。
// Copyright (C) 2026 CYQawa, YunX contributors
package com.yunx.android

import android.content.Context
import com.yunx.core.account.AccountStore
import com.yunx.core.announcement.AnnouncementApi
import com.yunx.core.announcement.InMemoryAnnouncementReadDao
import com.yunx.core.auth.AccountAuthBackupPort
import com.yunx.core.diagnostics.AndroidDiagnosticDispatcher
import com.yunx.core.diagnostics.AndroidZipFactory
import com.yunx.core.i18n.AndroidStringResourceResolver
import com.yunx.core.settings.AndroidPreferencesStorage
import com.yunx.core.settings.SettingPlatform
import com.yunx.core.settings.YunXPlatformServices
import com.yunx.core.settings.YunXServices
import com.yunx.core.storage.AndroidFileAccess
import com.yunx.core.storage.Clock
import com.yunx.core.storage.HttpResponse
import com.yunx.core.storage.HttpTransport
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object YunXAndroidServices {
    fun create(context: Context, accountStore: AccountStore): YunXServices {
        val appContext = context.applicationContext
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "yunx-diag").apply { isDaemon = true } }
        val http = object : HttpTransport {
            override fun get(url: String, headers: Map<String, String>): HttpResponse {
                return runCatching {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 8000
                        readTimeout = 12000
                        setRequestProperty("User-Agent", "YunX-Unified/2.0")
                        headers.forEach { (k, v) -> setRequestProperty(k, v) }
                    }
                    try {
                        val code = conn.responseCode
                        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                        HttpResponse(code, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
                    } finally {
                        conn.disconnect()
                    }
                }.getOrElse { HttpResponse(0, it.message.orEmpty()) }
            }
        }
        val platform = YunXPlatformServices(
            storage = AndroidPreferencesStorage(appContext.getSharedPreferences("yunx_settings", Context.MODE_PRIVATE)),
            files = AndroidFileAccess(),
            clock = object : Clock { override fun nowMillis(): Long = System.currentTimeMillis() },
            http = http,
            zipFactory = AndroidZipFactory(),
            stringResources = AndroidStringResourceResolver(
                appContext,
                { key -> appContext.resources.getIdentifier(key, "string", appContext.packageName) },
                YunXStringKeys.ALL,
            ),
            announcementApi = AnnouncementApi(http),
            readDao = InMemoryAnnouncementReadDao(),
            diagnosticDispatcher = AndroidDiagnosticDispatcher { block -> executor.execute { block() } },
            dataDir = appContext.filesDir.absolutePath,
            filesDir = appContext.filesDir.absolutePath,
            cacheDir = appContext.cacheDir.absolutePath,
            appVersion = "2.0.0",
            platformName = "android",
            platform = SettingPlatform.ANDROID,
            authBackup = AccountAuthBackupPort(accountStore),
        )
        return YunXServices(platform)
    }
}
