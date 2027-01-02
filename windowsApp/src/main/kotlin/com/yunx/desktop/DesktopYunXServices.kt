// YunX-Unified (云析) · AGPL-3.0-or-later
// 桌面端 AI-5 YunXServices 装配（由 MainAgent 合并胶水提供）。
// Copyright (C) 2026 CYQawa, YunX contributors
package com.yunx.desktop

import com.yunx.core.account.AccountStore
import com.yunx.core.announcement.AnnouncementApi
import com.yunx.core.auth.AccountAuthBackupPort
import com.yunx.core.diagnostics.JvmDiagnosticDispatcher
import com.yunx.core.diagnostics.JvmZipFactory
import com.yunx.core.i18n.JvmStringResourceResolver
import com.yunx.core.settings.JvmPreferencesStorage
import com.yunx.core.settings.SettingPlatform
import com.yunx.core.settings.YunXPlatformServices
import com.yunx.core.settings.YunXServices
import com.yunx.core.storage.Clock
import com.yunx.core.storage.HttpResponse
import com.yunx.core.storage.HttpTransport
import com.yunx.core.storage.JvmFileAccess
import com.yunx.core.storage.LegacyFileCredentialCipher
import com.yunx.desktop.platform.PlatformContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object DesktopYunXServices {
    fun create(accountStore: AccountStore): YunXServices {
        val files = JvmFileAccess()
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
        val resourcesRoot = findResourcesRoot()
        val storage = JvmPreferencesStorage(PlatformContext.settingsPrefs)
        val platform = YunXPlatformServices(
            storage = storage,
            files = files,
            clock = object : Clock { override fun nowMillis(): Long = System.currentTimeMillis() },
            http = http,
            zipFactory = JvmZipFactory(),
            stringResources = JvmStringResourceResolver(files, resourcesRoot),
            announcementApi = AnnouncementApi(http),
            readDao = StorageAnnouncementReadDao(storage),
            diagnosticDispatcher = JvmDiagnosticDispatcher(),
            legacyCrypto = LegacyFileCredentialCipher(
                keyFileProvider = {
                    val primary = File(PlatformContext.dbDir, LegacyFileCredentialCipher.KEY_FILE)
                    if (primary.isFile) primary else File(PlatformContext.dataDir, LegacyFileCredentialCipher.KEY_FILE)
                },
                dpapiUnwrap = { blob ->
                    runCatching {
                        com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(blob)
                    }.getOrNull()
                },
            ),
            accountSink = DesktopLegacyAccountSink(accountStore),
            dataDir = PlatformContext.dataDir.path,
            filesDir = PlatformContext.filesDir.path,
            cacheDir = PlatformContext.cacheDir.path,
            appVersion = readVersion(),
            platformName = "windows",
            platform = SettingPlatform.WINDOWS,
            authBackup = AccountAuthBackupPort(accountStore),
        )
        return YunXServices(platform)
    }

    private fun readVersion(): String = runCatching {
        File(PlatformContext.appRootDir, "version.txt").readLines().firstOrNull()?.trim()
    }.getOrNull()?.takeIf { it.isNotEmpty() } ?: "2.0.0"

    private fun findResourcesRoot(): String {
        var dir: File? = PlatformContext.appRootDir.canonicalFile
        repeat(4) {
            if (dir != null && File(dir, "resources/values/strings_settings.xml").isFile) return File(dir, "resources").path
            dir = dir?.parentFile
        }
        return File(PlatformContext.appRootDir, "resources").path
    }
}
