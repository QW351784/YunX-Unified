// YunX-Unified (云析) · AGPL-3.0-or-later · AI-5 回归用例
// 设置 schema 版本迁移 fixture：三端旧键 / 单位换算 / 平台线程 / 镜像 / 幂等
package com.yunx.core.settings

import com.yunx.core.storage.InMemoryKeyValueStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsSchemaMigrationTest {
    /** 旧三端混合偏好 fixture（Android SharedPreferences + Flutter Drift + Windows .properties）。 */
    private fun legacyFixture() = mapOf(
        "cloud_thumbnails" to "false",
        "file_name_multi_line" to "true",
        "dark_mode" to "2",
        "theme_seed_color" to "4283217297",
        "download_threads" to "64",
        "download_threads_quark" to "128",
        "download_threads_baidu" to "16",
        "download_threads_xunlei" to "512",
        "max_concurrent_downloads" to "5",
        "download_speed_limit" to "1048576",          // 字节/秒 → 1024 KB/s
        "download_buffer_size" to "131072",            // 字节 → 128 KB
        "slow_preempt_min_bps" to "65536",             // B/s → 64 KB/s
        "slow_preempt_min_age_ms" to "30000",          // ms → 30 s
        "proxy_enabled" to "true",
        "proxy_host" to "127.0.0.1",
        "proxy_port" to "7890",
        "github_mirror_prefix" to "https://gh.dpik.top/",
        "accept_prerelease_update" to "true",
        "diagnostic_mode" to "true",
        "download_debug" to "false",
        "multi_account_download" to "false",
        "multi_source_download" to "true",             // C1 关 ⇒ C2 强制关
        "db_encryption_level" to "strict",
        "ignore_ssl_cert" to "true",
        "close_behavior" to "tray",
        "window_startup_position" to "center",
        "clipboard_link_detection" to "false",
        "onboarding_shown" to "true",
    )

    @Test
    fun `v0 to v3 migrates legacy keys and units`() {
        val storage = InMemoryKeyValueStorage(legacyFixture())
        val report = SettingsSchemaMigration.migrate(storage)
        assertEquals(0, report.fromVersion)
        assertEquals(3, report.toVersion)
        assertTrue(report.writtenKeys > 20)
        val store = ValidatingSettingsStore(storage)
        assertEquals("false", store.get(SettingsKeys.CLOUD_THUMBNAILS))
        assertEquals("true", store.get(SettingsKeys.FILE_NAME_MULTI_LINE))
        assertEquals("2", store.get(SettingsKeys.THEME_MODE))
        assertEquals("64", store.get(SettingsKeys.DOWNLOAD_THREADS))
        assertEquals("5", store.get(SettingsKeys.MAX_CONCURRENT_DOWNLOADS))
        assertEquals("5", store.get(SettingsKeys.GOPEED_MAX_RUNNING))
        assertEquals("1024", store.get(SettingsKeys.SPEED_LIMIT_KBPS))
        assertEquals("128", store.get(SettingsKeys.READ_BUFFER_KB))
        assertEquals("64", store.get(SettingsKeys.SLOW_THRESHOLD_KBPS))
        assertEquals("30", store.get(SettingsKeys.SLOW_DURATION_SEC))
        assertEquals("manual", store.get(SettingsKeys.PROXY_MODE))
        assertEquals("127.0.0.1", store.get(SettingsKeys.PROXY_HOST))
        assertEquals("true", store.get(SettingsKeys.ACCEPT_PRERELEASE))
        assertEquals("true", store.get(SettingsKeys.DIAGNOSTIC_MODE_ENABLED))
        assertEquals("strict", store.get(SettingsKeys.DB_ENCRYPTION_LEVEL))
        assertEquals("tray", store.get(SettingsKeys.CLOSE_BEHAVIOR))
        assertEquals("center", store.get(SettingsKeys.WINDOW_POSITION))
        assertEquals("fixed", store.get(SettingsKeys.GITHUB_MIRROR_MODE))
        assertEquals("https://gh.dpik.top/", store.get(SettingsKeys.GITHUB_MIRROR_FIXED))
        assertEquals("baidu=16,quark=128", store.get(SettingsKeys.PLATFORM_DOWNLOAD_THREADS))
        assertNull(storage.read("download_speed_limit"))
        assertNull(storage.read("proxy_enabled"))
        assertNull(storage.read("download_threads_quark"))
        assertTrue(SettingsSchemaMigration.integrityCheck(store).isEmpty())
    }

    @Test
    fun `c2 is disabled when c1 is off`() {
        val store = ValidatingSettingsStore(InMemoryKeyValueStorage(legacyFixture()))
        assertEquals("false", store.get(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED))
        assertFalseC2(store)
    }
    private fun assertFalseC2(store: SettingsStore) {
        assertEquals("false", store.get(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED))
    }

    @Test
    fun `migration is idempotent and keeps version`() {
        val storage = InMemoryKeyValueStorage(legacyFixture())
        SettingsSchemaMigration.migrate(storage)
        val before = storage.snapshot()
        val again = SettingsSchemaMigration.migrate(storage)
        assertEquals(3, again.fromVersion)
        assertEquals(before, storage.snapshot())
        assertEquals(3, SettingsSchemaMigration.currentVersion(storage))
    }

    @Test
    fun `proxy_enabled false falls back to direct`() {
        val storage = InMemoryKeyValueStorage(mapOf("proxy_enabled" to "false"))
        SettingsSchemaMigration.migrate(storage)
        assertEquals("direct", ValidatingSettingsStore(storage).get(SettingsKeys.PROXY_MODE))
    }

    @Test
    fun `mirror fastest cache becomes fixed mirror value`() {
        val storage = InMemoryKeyValueStorage(mapOf("github_mirror_fastest" to "https://mirror.example/"))
        SettingsSchemaMigration.migrate(storage)
        assertEquals("https://mirror.example/", ValidatingSettingsStore(storage).get(SettingsKeys.GITHUB_MIRROR_FIXED))
    }

    @Test
    fun `unknown values fall back to schema default after migration`() {
        val storage = InMemoryKeyValueStorage(mapOf("download_threads" to "99999", "download_engine" to "???"))
        SettingsSchemaMigration.migrate(storage)
        val store = ValidatingSettingsStore(storage)
        assertEquals("512", store.get(SettingsKeys.DOWNLOAD_THREADS))
        assertEquals("builtin", store.get(SettingsKeys.DOWNLOAD_ENGINE))
    }
}
