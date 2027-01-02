// YunX-Unified (云析) · AGPL-3.0-or-later · AI-5 回归用例
// 统一设置 schema：契约键名 / 默认值 / 范围 / 二次确认 / 重置 / 平台过滤 / C1C2 联动
package com.yunx.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsSchemaTest {
    /** docs/公共接口契约与工程结构.md §1.3 冻结键名，一个都不能少。 */
    private val contractKeys = listOf(
        "cloudThumbnails", "fileNameMultiLine", "hideUnloggedDrives", "driveOrder", "openFolderAfterDownload",
        "downloadEngine", "downloadThreads", "platformDownloadThreads", "maxConcurrentDownloads", "speedLimitKbps",
        "downloadDir", "gopeedMaxRunning", "multiAccountDownloadEnabled", "multiSourceDownloadEnabled",
        "http2Enabled", "readBufferKb", "slowPreemptEnabled", "slowThresholdKbps", "slowDurationSec",
        "singleThreadDirectWrite", "multiThreadDirectWrite", "homeShortcutsEnabled", "detailedFileNaming",
        "batchDownloadNewFolder", "keepDownloadWhenLocked", "notificationShowSpeed", "fullSha256Enabled",
        "downloadDebugEnabled",
        "proxyMode", "proxyHost", "proxyPort", "githubMirrorMode", "githubMirrorFixed", "githubMirrorCustom",
        "acceptPrerelease", "ignoredVersion", "lastUpdateCheck",
        "storageDownloadDir", "storageCacheDir", "storageDbDir", "dbEncryptionLevel", "ignoreSslCert",
        "diagnosticModeEnabled",
        "language", "themeMode", "themeColorMode", "themeSeedColor", "dynamicColorEnabled", "appIconVariant",
        "clipboardSuggestEnabled", "onboardingShown", "windowPosition", "closeBehavior", "renderBackend",
        "ffmpegPreviewEngine", "ffmpegEngineKey",
    )

    @Test
    fun `frozen contract keys are all present`() {
        contractKeys.forEach { key ->
            assertTrue(SettingsSchema.contains(key), "缺少契约键: $key")
            assertTrue(SettingsSchema.validate(key, SettingsSchema.spec(key)!!.default) == null, "默认值非法: $key")
        }
        assertTrue(SettingsSchema.keys().size >= contractKeys.size)
    }

    @Test
    fun `schema defaults match legacy three apps`() {
        assertEquals("true", SettingsSchema.spec(SettingsKeys.CLOUD_THUMBNAILS)!!.default)
        assertEquals("32", SettingsSchema.spec(SettingsKeys.DOWNLOAD_THREADS)!!.default)
        assertEquals("builtin", SettingsSchema.spec(SettingsKeys.DOWNLOAD_ENGINE)!!.default)
        assertEquals("3", SettingsSchema.spec(SettingsKeys.MAX_CONCURRENT_DOWNLOADS)!!.default)
        assertEquals("64", SettingsSchema.spec(SettingsKeys.READ_BUFFER_KB)!!.default)
        assertEquals("12", SettingsSchema.spec(SettingsKeys.SLOW_THRESHOLD_KBPS)!!.default)
        assertEquals("15", SettingsSchema.spec(SettingsKeys.SLOW_DURATION_SEC)!!.default)
        assertEquals("true", SettingsSchema.spec(SettingsKeys.SLOW_PREEMPT_ENABLED)!!.default)
        assertEquals("false", SettingsSchema.spec(SettingsKeys.HTTP2_ENABLED)!!.default)
        assertEquals("normal", SettingsSchema.spec(SettingsKeys.DB_ENCRYPTION_LEVEL)!!.default)
        assertEquals("zh-Hans", SettingsSchema.spec(SettingsKeys.LANGUAGE)!!.default)
        assertEquals("ask", SettingsSchema.spec(SettingsKeys.CLOSE_BEHAVIOR)!!.default)
        assertEquals("auto", SettingsSchema.spec(SettingsKeys.FFMPEG_PREVIEW_ENGINE)!!.default)
        assertEquals(0xFF415F91L.toString(), SettingsSchema.spec(SettingsKeys.THEME_SEED_COLOR)!!.default)
    }

    @Test
    fun `normalize coerces ranges and enums`() {
        assertEquals("512", SettingsSchema.normalize(SettingsKeys.DOWNLOAD_THREADS, "99999"))
        assertEquals("1", SettingsSchema.normalize(SettingsKeys.DOWNLOAD_THREADS, "0"))
        assertEquals("32", SettingsSchema.normalize(SettingsKeys.DOWNLOAD_THREADS, "not-a-number"))
        assertEquals("builtin", SettingsSchema.normalize(SettingsKeys.DOWNLOAD_ENGINE, "unknown"))
        assertEquals("direct", SettingsSchema.normalize(SettingsKeys.PROXY_MODE, "???"))
        assertEquals("true", SettingsSchema.normalize(SettingsKeys.CLOUD_THUMBNAILS, "TRUE"))
        assertEquals("uc=16,quark=64", SettingsSchema.normalizeMap("uc=16,quark=999,quark=64,"))
        assertEquals("xunlei=8", SettingsSchema.normalizeMap("xunlei=512"))
    }

    @Test
    fun `risky settings require confirmation and confirm token applies`() {
        val store = ValidatingSettingsStore(com.yunx.core.storage.InMemoryKeyValueStorage())
        assertEquals(SetResult.CONFIRM_REQUIRED, store.setBoolean(SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED, true))
        assertEquals("false", store.get(SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED))
        assertEquals(SetResult.OK, store.requestConfirmation(SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED, "true").apply())
        assertTrue(store.getBoolean(SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED))
        // 关闭 C1 时强制关掉 C2（桌面版 disableMultiSource 口径）
        store.requestConfirmation(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED, "true").apply()
        assertTrue(SettingsRepository(store).multiSourceActive())
        store.requestConfirmation(SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED, "false").apply()
        assertFalse(SettingsRepository(store).multiSourceActive())
        assertFalse(store.getBoolean(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED))
    }

    @Test
    fun `platform specific settings are filtered`() {
        val android = ValidatingSettingsStore(com.yunx.core.storage.InMemoryKeyValueStorage(), SettingPlatform.ANDROID)
        val windows = ValidatingSettingsStore(com.yunx.core.storage.InMemoryKeyValueStorage(), SettingPlatform.WINDOWS)
        assertTrue(android.visible(SettingsSchema.spec(SettingsKeys.DYNAMIC_COLOR_ENABLED)!!))
        assertFalse(windows.visible(SettingsSchema.spec(SettingsKeys.DYNAMIC_COLOR_ENABLED)!!))
        assertEquals(SetResult.INVALID, windows.setBoolean(SettingsKeys.DYNAMIC_COLOR_ENABLED, true))
        assertEquals(SetResult.INVALID, android.set(SettingsKeys.CLOSE_BEHAVIOR, "tray"))
    }

    @Test
    fun `observers see changes and reset restores defaults`() {
        val seen = mutableListOf<Pair<String, String>>()
        val store = ValidatingSettingsStore(com.yunx.core.storage.InMemoryKeyValueStorage())
        val dispose = store.observe { key, value -> seen.add(key to value) }
        store.set(SettingsKeys.DOWNLOAD_THREADS, "128")
        assertEquals("128", store.get(SettingsKeys.DOWNLOAD_THREADS))
        assertTrue(seen.any { it.first == SettingsKeys.DOWNLOAD_THREADS })
        store.resetToDefaults("DOWNLOAD")
        assertEquals("32", store.get(SettingsKeys.DOWNLOAD_THREADS))
        // 状态型键不参与重置（onboardingShown / lastUpdateCheck / schemaVersion）
        store.setBoolean(SettingsKeys.ONBOARDING_SHOWN, true)
        store.resetToDefaults()
        assertTrue(store.getBoolean(SettingsKeys.ONBOARDING_SHOWN))
        dispose()
        store.set(SettingsKeys.DOWNLOAD_THREADS, "64")
        assertEquals(2, seen.count { it.first == SettingsKeys.DOWNLOAD_THREADS })
    }

    @Test
    fun `xunlei threads fixed at eight and experimental reset works`() {
        val store = ValidatingSettingsStore(com.yunx.core.storage.InMemoryKeyValueStorage())
        val repo = SettingsRepository(store)
        assertEquals(8, repo.downloadThreadsFor("xunlei"))
        repo.setPlatformDownloadThreads("xunlei", 128)
        assertEquals(8, repo.downloadThreadsFor("xunlei"))
        repo.setPlatformDownloadThreads("quark", 64)
        assertEquals(64, repo.downloadThreadsFor("quark"))
        assertEquals(32, repo.downloadThreadsFor("baidu"))
        store.set(SettingsKeys.HTTP2_ENABLED, "true")
        store.set(SettingsKeys.READ_BUFFER_KB, "2048")
        repo.resetExperimentalFeatures()
        assertEquals("false", store.get(SettingsKeys.HTTP2_ENABLED))
        assertEquals("64", store.get(SettingsKeys.READ_BUFFER_KB))
    }

    @Test
    fun `settings page model exposes schema-driven items`() {
        val store = ValidatingSettingsStore(com.yunx.core.storage.InMemoryKeyValueStorage(), SettingPlatform.ANDROID)
        val model = SettingsPageModel(store) { key -> key }
        val items = model.items(SettingsRoute.DOWNLOAD)
        assertTrue(items.any { it.spec.key == SettingsKeys.DOWNLOAD_THREADS })
        assertTrue(items.none { it.spec.key == SettingsKeys.CLOSE_BEHAVIOR })
        assertTrue(model.routes(isWindows = false).any { it == SettingsRoute.ANDROID_SYSTEM })
        assertTrue(model.routes(isWindows = true).none { it == SettingsRoute.ANDROID_SYSTEM })
    }
}
