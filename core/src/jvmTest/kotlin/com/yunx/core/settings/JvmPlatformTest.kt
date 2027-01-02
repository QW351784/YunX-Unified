// YunX-Unified (云析) · AGPL-3.0-or-later · AI-5 回归用例
// JVM 平台实现与统一装配 / 认证备份入口
package com.yunx.core.settings

import com.yunx.core.announcement.Announcement
import com.yunx.core.announcement.AnnouncementApiClient
import com.yunx.core.announcement.AnnouncementPage
import com.yunx.core.announcement.AnnouncementResult
import com.yunx.core.announcement.InMemoryAnnouncementReadDao
import com.yunx.core.i18n.JvmStringResourceResolver
import com.yunx.core.storage.HttpResponse
import com.yunx.core.storage.HttpTransport
import com.yunx.core.storage.InMemoryFileAccess
import com.yunx.core.storage.JvmFileAccess
import com.yunx.core.storage.MutableClock
import com.yunx.core.storage.ZipFactory
import com.yunx.core.storage.ZipWriter
import com.yunx.core.diagnostics.JvmZipFactory
import java.io.File
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class StubHttp : HttpTransport {
    override fun get(url: String, headers: Map<String, String>) = HttpResponse(200, "")
}
private class StubAnnouncementApi : AnnouncementApiClient {
    override fun fetchPage(page: Int, pageSize: Int): AnnouncementResult<AnnouncementPage> =
        AnnouncementResult.Success(AnnouncementPage(list = listOf(Announcement("1", "公告", "摘要", isPinned = true))))
    override fun fetchDetail(id: String): AnnouncementResult<Announcement> =
        AnnouncementResult.Success(Announcement("1", "公告", "摘要", content = "正文"))
}
private class StubZipFactory : ZipFactory {
    override fun create(path: String): ZipWriter = object : ZipWriter {
        override fun put(entryName: String, content: ByteArray) = Unit
        override fun finish() = Unit
    }
}
private class StubBackup : AuthBackupPort {
    override fun export(passphrase: String, targetDir: String): Result<String> = Result.success("$targetDir/auth.yunx")
    override fun import(path: String, passphrase: String?): Result<Int> = Result.success(3)
}

class JvmPlatformTest {
    private fun tempDir(name: String) = File(System.getProperty("java.io.tmpdir"), "yunx-ai5-$name-${System.nanoTime()}").apply { mkdirs() }

    @Test
    fun `jvm properties storage round trips and survives reopen`() {
        val file = File(tempDir("prefs"), "settings.properties")
        val storage = JvmPropertiesStorage(file)
        storage.write("downloadThreads", "64")
        storage.write("language", "fr")
        assertEquals("64", storage.read("downloadThreads"))
        assertEquals(setOf("downloadThreads", "language"), storage.keys())
        val reopened = JvmPropertiesStorage(file)
        assertEquals("fr", reopened.read("language"))
        reopened.remove("downloadThreads")
        assertEquals(null, JvmPropertiesStorage(file).read("downloadThreads"))
    }

    @Test
    fun `jvm file access lists copies and deletes`() {
        val dir = tempDir("files")
        val files = JvmFileAccess()
        val base = dir.absolutePath
        files.writeText("$base/a/b.txt", "hello")
        assertEquals("hello", files.readText("$base/a/b.txt"))
        assertTrue(files.list(base).any { it.name == "a" })
        assertTrue(files.copy("$base/a/b.txt", "$base/c/b.txt"))
        assertEquals("hello", files.readText("$base/c/b.txt"))
        assertEquals(5L, files.size("$base/a/b.txt"))
        assertTrue(files.delete("$base/c/b.txt"))
    }

    @Test
    fun `jvm zip factory writes a real zip`() {
        val dir = tempDir("zip")
        val zip = File(dir, "out.zip")
        val writer = JvmZipFactory().create(zip.absolutePath)
        assertNotNull(writer)
        writer.put("a.txt", "hello".toByteArray())
        writer.finish()
        ZipFile(zip).use { zf ->
            assertEquals("hello", String(zf.getInputStream(zf.getEntry("a.txt")).readBytes()))
        }
    }

    @Test
    fun `services assembly exposes frozen contracts`() {
        val root = File(System.getProperty("user.dir")).let { base ->
            var d = base.canonicalFile
            repeat(5) {
                if (File(d, "resources/values/strings_settings.xml").isFile) return@let d
                d = d.parentFile ?: return@let d
            }
            d
        }
        val platform = YunXPlatformServices(
            storage = com.yunx.core.storage.InMemoryKeyValueStorage(),
            files = InMemoryFileAccess(),
            clock = MutableClock(),
            http = StubHttp(),
            zipFactory = StubZipFactory(),
            stringResources = JvmStringResourceResolver(root = "$root/resources"),
            announcementApi = StubAnnouncementApi(),
            readDao = InMemoryAnnouncementReadDao(),
            authBackup = StubBackup(),
            dataDir = "/data", filesDir = "/data/files", cacheDir = "/data/cache",
            platform = SettingPlatform.WINDOWS,
        )
        val services = YunXServices(platform)
        assertEquals("builtin", services.repository.downloadEngine)
        assertEquals(32, services.repository.downloadThreads)
        assertNotNull(services.diagnosticLog)
        assertFalse(services.diagnostics.isEnabled())
        assertEquals("设置", services.strings["settings_title"])
        assertEquals(169, services.strings.size())
        assertEquals("1", services.announcements.checkOnStartup()?.id)
        assertNotNull(services.announcements.cachedDetail("1") ?: services.announcements.detail("1"))
        assertTrue(services.pageModel.items(SettingsRoute.DOWNLOAD).isNotEmpty())
        assertNotNull(services.logViewModel)
        assertNotNull(services.onboarding)
        assertNotNull(services.storageMigrator)
        assertNotNull(services.legacyMigrator)
    }

    @Test
    fun `auth backup coordinator validates passphrase and delegates`() {
        val files = InMemoryFileAccess()
        val store = ValidatingSettingsStore(com.yunx.core.storage.InMemoryKeyValueStorage())
        val coordinator = AuthBackupCoordinator(StubBackup(), store, files)
        assertTrue(coordinator.validatePassphrase("1234567") != null)
        assertEquals(null, coordinator.validatePassphrase("12345678"))
        assertFalse(coordinator.export("short").success)
        assertTrue(coordinator.export("12345678", "/backups").success)
        assertEquals("/backups", store.get(SettingsKeys.AUTH_BACKUP_DIR))
        files.writeText("/backups/auth.yunx", "data")
        assertTrue(coordinator.import("/backups/auth.yunx", "12345678").success)
        assertFalse(coordinator.import("/missing", null).success)
    }
}
