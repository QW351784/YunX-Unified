// YunX-Unified (云析) · AGPL-3.0-or-later · AI-5 回归用例
// 旧三端迁移 fixture / 两次启动校验 / 幂等 / yunx.db schema / 储存目录搬迁四准则
package com.yunx.core.storage.migrations

import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.SettingsSchema
import com.yunx.core.settings.SettingsSchemaMigration
import com.yunx.core.settings.ValidatingSettingsStore
import com.yunx.core.storage.InMemoryFileAccess
import com.yunx.core.storage.InMemoryKeyValueStorage
import com.yunx.core.storage.LegacyCrypto
import com.yunx.core.storage.MutableClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeTableReader(
    private val rowsByTable: Map<String, List<Map<String, String>>>,
) : LegacyTableReader {
    var closed = false
    override fun tables(): Set<String> = rowsByTable.keys
    override fun rows(table: String): List<Map<String, String>> = rowsByTable[table].orEmpty()
    override fun close() { closed = true }
}

private class FakeDbExecutor(initial: Int = 0) : DbExecutor {
    private var version = initial
    val sql = mutableListOf<String>()
    override fun execute(sql: String) { this.sql.add(sql) }
    override fun query(sql: String): List<Map<String, String>> = emptyList()
    override fun userVersion(): Int = version
    override fun setUserVersion(version: Int) { this.version = version }
}

private class RecordingSink : LegacyAccountSink {
    val accounts = mutableListOf<LegacyAccount>()
    override fun upsert(account: LegacyAccount) { accounts.add(account) }
}

class LegacyMigrationTest {
    private val androidFiles = mapOf(
        "/old/android/databases/yunx.db" to "sqlite",
        "/old/android/shared_prefs/yunx_settings.xml" to """<?xml version="1.0"?><map>
            <boolean name="cloud_thumbnails" value="false"/>
            <int name="download_threads" value="64"/>
            <string name="proxy_host">127.0.0.1</string>
        </map>""",
        "/old/android/shared_prefs/.yunx" to "encrypted-backup",
    )
    private val androidSource = LegacySourceSet(LegacyOrigin.ANDROID, "/old/android/databases", "/old/android/shared_prefs")
    private val androidRows = mapOf(
        "quark_account" to listOf(mapOf("id" to "1", "cookie" to "yunx:v1:QUARK_CIPHER", "nickname" to "主号", "isPrimary" to "1")),
        "xunlei_account" to listOf(mapOf("id" to "7", "accessToken" to "plain-token", "authType" to "web")),
        "video_account" to listOf(mapOf("id" to "9", "platform" to "bilibili", "cookie" to "video-cookie")),
    )

    @Test
    fun `android fixture migrates accounts prefs and backup`() {
        val storage = InMemoryKeyValueStorage()
        val files = InMemoryFileAccess(androidFiles)
        val sink = RecordingSink()
        val migrator = LegacyMigrator(storage, files, MutableClock(), object : LegacyCrypto {
            override fun decrypt(purpose: String, stored: String): String? = null
        }, sink)
        migrator.readerFactory = { FakeTableReader(androidRows) }
        val report = migrator.runOnBoot(listOf(androidSource))
        assertEquals(MigrationState.PENDING_FIRST_BOOT, report.origins[0].state)
        assertEquals(3, report.totalImported)
        assertEquals(1, report.totalInvalid)          // Keystore 解不开 → 保留密文并标失效
        assertEquals(1, report.origins[0].backupFiles)
        val quark = sink.accounts.first { it.id == "legacy:quark_account:1" }
        assertEquals("yunx:v1:QUARK_CIPHER", quark.credential["cookie"])
        assertTrue(quark.invalid)
        assertTrue(quark.primary)
        assertEquals("video:bilibili", sink.accounts.first { it.id == "legacy:video_account:9" }.platform)
        assertTrue(sink.accounts.any { it.credential["authType"] == "web" })
        val store = ValidatingSettingsStore(storage)
        assertEquals("false", store.get(SettingsKeys.CLOUD_THUMBNAILS))
        assertEquals("64", store.get(SettingsKeys.DOWNLOAD_THREADS))
        assertEquals("127.0.0.1", store.get(SettingsKeys.PROXY_HOST))
        assertEquals(3, SettingsSchemaMigration.currentVersion(storage))
        // 旧文件一个都没删改
        assertTrue(files.exists("/old/android/databases/yunx.db"))
        assertTrue(files.exists("/old/android/shared_prefs/yunx_settings.xml"))
    }

    @Test
    fun `two boots verify then idempotent`() {
        val storage = InMemoryKeyValueStorage()
        val files = InMemoryFileAccess(androidFiles)
        val sink = RecordingSink()
        val crypto = object : LegacyCrypto {
            override fun decrypt(purpose: String, stored: String) = "decrypted-$purpose"
        }
        val m = LegacyMigrator(storage, files, MutableClock(), crypto, sink)
        m.readerFactory = { FakeTableReader(androidRows) }
        val first = m.runOnBoot(listOf(androidSource))
        assertEquals(MigrationState.PENDING_FIRST_BOOT, first.origins[0].state)
        assertFalse(first.allVerified)
        val second = m.runOnBoot(listOf(androidSource))
        assertEquals(MigrationState.DONE, second.origins[0].state)
        assertTrue(second.allVerified)
        val third = m.runOnBoot(listOf(androidSource))
        assertEquals(MigrationState.DONE, third.origins[0].state)
        assertEquals(3, sink.accounts.size) // 不重复导入
        assertEquals("decrypted-quark.cookie", sink.accounts.first { it.id.endsWith(":1") }.credential["cookie"])
        assertFalse(sink.accounts.first { it.id.endsWith(":1") }.invalid)
    }

    @Test
    fun `flutter and windows fixtures migrate in one boot`() {
        val storage = InMemoryKeyValueStorage()
        val files = InMemoryFileAccess(mapOf(
            "/old/flutter/databases/yunx.db" to "sqlite",
            "/old/flutter/databases/settings_snapshot.properties" to "cloud_thumbnails=false\ndark_mode=2\n",
            "/old/flutter/shared_prefs/FlutterSharedPreferences.xml" to "<map><boolean name=\"hide_unlogged_drives\" value=\"true\"/></map>",
            "/old/flutter/shared_prefs/.yunx" to "backup",
            "/old/win/.yunx-desktop/yunx-desktop.properties" to "download_threads=48\nproxy_mode=manual\ndiagnostic_mode=true\nfoo=ignored\n",
            "/old/win/.yunx-desktop/db_dir.txt" to "/old/win/db",
            "/old/win/.yunx-desktop/yunx.db" to "sqlite",
        ))
        val sink = RecordingSink()
        val m = LegacyMigrator(storage, files, MutableClock(), object : LegacyCrypto {
            override fun decrypt(purpose: String, stored: String) = null
        }, sink)
        m.readerFactory = { FakeTableReader(mapOf("pan123_account" to listOf(mapOf("id" to "3", "accessToken" to "t")))) }
        val sources = listOf(
            LegacySourceSet(LegacyOrigin.FLUTTER, "/old/flutter/databases", "/old/flutter/shared_prefs"),
            LegacySourceSet(LegacyOrigin.WINDOWS, "/old/win/.yunx-desktop", "/old/win/.yunx-desktop"),
        )
        val report = m.runOnBoot(sources)
        assertEquals(2, report.origins.size)
        // Flutter 旧库 1 条 + Windows 旧 yunx.db 1 条（同一 readerFactory fixture）
        assertEquals(2, report.totalImported)
        val store = ValidatingSettingsStore(storage)
        assertEquals("false", store.get(SettingsKeys.CLOUD_THUMBNAILS))
        assertEquals("2", store.get(SettingsKeys.THEME_MODE))
        assertEquals("true", store.get(SettingsKeys.HIDE_UNLOGGED_DRIVES))
        assertEquals("48", store.get(SettingsKeys.DOWNLOAD_THREADS))
        assertEquals("manual", store.get(SettingsKeys.PROXY_MODE))
        assertEquals("true", store.get(SettingsKeys.DIAGNOSTIC_MODE_ENABLED))
        assertEquals("/old/win/db", storage.read("db_dir"))
        assertTrue(storage.read("foo") == null)
    }

    @Test
    fun `legacy table specs cover all flutter tables`() {
        val names = LegacySources.TABLE_SPECS.map { it.table }
        assertEquals(11, names.size)
        assertTrue(names.containsAll(listOf("quark_account", "uc_account", "baidu_account", "c139_account",
            "pan115_account", "lanzou_account", "pan123_account", "guangya_account", "ilanzou_account",
            "xunlei_account", "video_account")))
        assertTrue(LegacySources.TABLE_SPECS.first { it.table == "c139_account" }.fields.any { it.column == "authorization" })
        assertTrue(LegacySources.TABLE_SPECS.first { it.table == "xunlei_account" }.fields.any { it.column == "authType" })
        assertEquals("video.cookie", LegacySources.TABLE_SPECS.first { it.table == "video_account" }.fields.single().purposeField)
    }

    @Test
    fun `db schema upgrades from 0 to 4 in order`() {
        val db = FakeDbExecutor(0)
        val report = YunxDbSchema.upgrade(db)
        assertTrue(report.changed)
        assertEquals(listOf(1, 2, 3, 4), report.appliedVersions)
        assertEquals(4, report.toVersion)
        assertTrue(db.sql.any { it.contains("CREATE TABLE IF NOT EXISTS settings") })
        assertTrue(db.sql.any { it.contains("announcement_reads") })
        assertTrue(db.sql.any { it.contains("idx_history_created_at") })
        assertEquals(emptyList(), YunxDbSchema.upgrade(db).appliedVersions)
    }

    @Test
    fun `storage migration obeys four rules`() {
        val files = InMemoryFileAccess(mapOf(
            "/src/cache/download_tmp/1/part_0" to "a",
            "/src/cache/merge/hls_1" to "b",
            "/src/cache/jcef-bundle/libcef.dll" to "jcef",
            "/src/cache/.yunx-jcef-running" to "1",
            "/src/db/yunx.db" to "db",
            "/src/db/credential.key" to "key",
            "/src/db/yunx.db-wal" to "wal",
            "/src/db/yunx.db-shm" to "shm",
            "/target/yunx.db" to "existing",
            "/src/logs/app.log" to "log",
            "/src/download_tmp/x" to "chunk",
        ))
        val storage = InMemoryKeyValueStorage()
        val migrator = StorageMigrator(files, storage)
        // 规则 2：目标已存在 yunx.db 一律拒绝
        assertTrue(migrator.checkDatabaseTarget("/target")!!.contains("已存在数据库文件"))
        assertEquals(null, migrator.checkWritable("/empty"))
        // 规则 1：只拷贝不删除；密钥必须跟着库走
        val dbReport = migrator.migrateDatabase("/src/db", "/newdb")
        assertEquals(4, dbReport.copiedFiles)
        assertTrue(files.isFile("/src/db/yunx.db"))
        assertTrue(files.isFile("/newdb/credential.key"))
        migrator.rememberCleanup(com.yunx.core.storage.StorageKind.DB, "/src/db")
        assertEquals("/src/db", migrator.pendingCleanup(com.yunx.core.storage.StorageKind.DB))
        // 规则 4：目标在源内部不自我嵌套、自愈目录不拷贝
        val report = migrator.migrateCache("/src/cache", "/src/cache/moved")
        assertTrue(report.copiedFiles >= 3)
        assertTrue(files.isFile("/src/cache/moved/download_tmp/1/part_0"))
        assertFalse(files.exists("/src/cache/moved/moved"))
        assertFalse(files.exists("/src/cache/moved/jcef-bundle"))
        assertTrue(report.selfHealingEntries > 0)
        // 共享位置只搬自有条目
        val shared = migrator.migrateCache("/src", "/shared-target", sharedLocation = true)
        assertEquals(2, shared.copiedFiles)
        assertTrue(files.isFile("/shared-target/logs/app.log"))
        assertFalse(files.exists("/shared-target/db/credential.key"))
        assertFalse(files.exists("/shared-target/cache"))
    }

    @Test
    fun `pref parsers handle xml properties and escaping`() {
        val xml = LegacyPrefsImporter.fromXml("<map><string name=\"a\">A&amp;B\\nC</string><boolean name=\"b\" value=\"false\"/></map>")
        assertEquals("A&B\nC", xml["a"])
        assertEquals("false", xml["b"])
        val props = LegacyPrefsImporter.fromProperties("# comment\nproxy_mode=system\nproxy_port : 8080\n")
        assertEquals("system", props["proxy_mode"])
        assertEquals("8080", props["proxy_port"])
        assertEquals(2, LegacyPrefsImporter.apply(props, InMemoryKeyValueStorage()))
        assertTrue(SettingsSchema.spec(SettingsKeys.PROXY_MODE)!!.allowed.contains("system"))
    }
}
