// YunX-Unified (云析) · AGPL-3.0-or-later · AI-5 回归用例
// 公告时间/未读/启动弹窗/详情缓存、支持开发者兜底、关于与首次引导
package com.yunx.core.announcement

import com.yunx.core.settings.SettingPlatform
import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.ValidatingSettingsStore
import com.yunx.core.settings.YunXServices
import com.yunx.core.settings.YunXPlatformServices
import com.yunx.core.storage.HttpResponse
import com.yunx.core.storage.HttpTransport
import com.yunx.core.storage.InMemoryFileAccess
import com.yunx.core.storage.InMemoryKeyValueStorage
import com.yunx.core.storage.MutableClock
import com.yunx.core.support.AboutAction
import com.yunx.core.support.AboutInfo
import com.yunx.core.support.OnboardingController
import com.yunx.core.support.SupportController
import com.yunx.core.support.SupportJsonParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class FakeHttp(private var body: String, private var code: Int = 200) : HttpTransport {
    override fun get(url: String, headers: Map<String, String>): HttpResponse = HttpResponse(code, body)
    fun set(body: String, code: Int = 200) { this.body = body; this.code = code }
}

private class FakeApi(private val list: List<Announcement>) : AnnouncementApiClient {
    var detailCalls = 0
    override fun fetchPage(page: Int, pageSize: Int): AnnouncementResult<AnnouncementPage> =
        AnnouncementResult.Success(AnnouncementPage(total = list.size, page = 1, pageSize = 100, totalPages = 1, hasMore = false, list = list))
    override fun fetchDetail(id: String): AnnouncementResult<Announcement> {
        detailCalls++
        return list.firstOrNull { it.id == id }?.let { AnnouncementResult.Success(it.copy(content = "正文-$id")) }
            ?: AnnouncementResult.Failure("not found")
    }
}

class AnnouncementSupportTest {
    private val now = 1767225600000L // 2026-01-01T00:00:00Z

    @Test
    fun `announcement time accepts iso and falls back to createdAt`() {
        assertEquals(1767225600000L, AnnouncementTime.parse("2026-01-01T00:00:00Z"))
        assertEquals(1767225600000L, AnnouncementTime.parse("2026-01-01 00:00:00"))
        assertEquals(1767196800000L, AnnouncementTime.parse("2026-01-01T00:00:00+08:00"))
        assertEquals(null, AnnouncementTime.parse(null))
        val item = Announcement("a", "标题", "摘要", createdAt = "2026-01-01T00:00:00Z")
        assertEquals(now, item.effectiveMillis)
        assertTrue(item.pinnedAt(now).not())
    }

    @Test
    fun `pinned popup only for unread non-expired`() {
        val pinned = Announcement("p", "置顶", "摘要", isPinned = true, sortOrder = 10,
            pinExpireAt = "2026-02-01T00:00:00Z", createdAt = "2026-01-01T00:00:00Z")
        val expired = Announcement("e", "过期", "摘要", isPinned = true, sortOrder = 99,
            pinExpireAt = "2025-12-01T00:00:00Z")
        val plain = Announcement("n", "普通", "摘要", createdAt = "2026-01-01T00:00:00Z")
        val store = AnnouncementReadStore(InMemoryAnnouncementReadDao(), ValidatingSettingsStore(InMemoryKeyValueStorage()))
        assertEquals(pinned, store.popupCandidate(listOf(plain, expired, pinned), now))
        assertEquals(3, store.unreadCount(listOf(plain, expired, pinned)))
        store.markRead("p")
        assertEquals(pinned, store.ordered(listOf(plain, expired, pinned), now).first())
        assertEquals(2, store.unreadCount(listOf(plain, expired, pinned)))
    }

    @Test
    fun `startup check once detail cached and read marked`() {
        val items = listOf(Announcement("1", "A", "a", isPinned = true, createdAt = "2026-01-01T00:00:00Z"))
        val api = FakeApi(items)
        val readDao = InMemoryAnnouncementReadDao()
        val settingsStore = ValidatingSettingsStore(InMemoryKeyValueStorage())
        val readStore = AnnouncementReadStore(readDao, settingsStore)
        val controller = AnnouncementController(api, readStore, MutableClock(now))
        assertEquals("1", controller.checkOnStartup()?.id)
        assertEquals(null, controller.checkOnStartup())
        assertEquals(0, controller.unreadBadge())
        assertTrue(readDao.readIds().contains("1"))
        assertEquals(SettingsKeys.ANNOUNCEMENT_LAST_SEEN_ID.let { settingsStore.get(it) }, "1")
        assertTrue(controller.detail("1") is AnnouncementResult.Success)
        assertTrue(controller.detail("1") is AnnouncementResult.Success)
        assertEquals(1, api.detailCalls) // 详情按 id 缓存，避免 viewCount 重复 +1
        assertNotNull(controller.cachedDetail("1"))
    }

    @Test
    fun `announcement api respects success field and parses json`() {
        val body = """{"success":true,"data":{"total":1,"page":1,"pageSize":100,"totalPages":1,"hasMore":false,
            "list":[{"id":"x","title":"标题","summary":"摘要","isPinned":true,"publishAt":"2026-01-01T00:00:00Z",
            "publisher":{"name":"云析"},"viewCount":12,"images":["a.png","a.png","b.png"]}]}}"""
        val http = FakeHttp(body)
        val api = AnnouncementApi(http, "https://example.test")
        val page = api.fetchPage()
        assertTrue(page is AnnouncementResult.Success)
        val item = (page as AnnouncementResult.Success).data.list.single()
        assertEquals("标题", item.title)
        assertEquals("云析", item.displayPublisher)
        assertEquals(listOf("a.png", "b.png"), item.images)
        assertEquals(now, item.effectiveMillis)
        http.set("""{"success":false,"message":"维护中"}""")
        assertTrue(api.fetchPage() is AnnouncementResult.Failure)
        http.set("not-json")
        assertTrue(api.fetchPage() is AnnouncementResult.Failure)
    }

    @Test
    fun `support falls back to cache then builtin on network failure`() {
        val http = FakeHttp("""{"data":[{"name":"Alice","role":"Maintainer","bio":"hi"}]}""")
        val files = InMemoryFileAccess()
        val store = ValidatingSettingsStore(InMemoryKeyValueStorage())
        val controller = SupportController(http, files, store, "https://example.test/dev", "/cache/support/developers.txt")
        val lines = SupportJsonParser.toLines("""{"data":[{"name":"Alice","role":"Maintainer","bio":"hi"}]}""")
        http.set(lines)
        assertEquals("Alice", controller.developers().first().name)
        assertTrue(files.exists("/cache/support/developers.txt"))
        http.set("", 503)
        assertEquals("Alice", controller.developers().first().name) // 缓存兜底
        files.delete("/cache/support/developers.txt")
        assertEquals(2, controller.developers().size) // 内置兜底
        assertTrue(controller.saveDonateQr(byteArrayOf(1, 2, 3), "/downloads"))
        assertTrue(controller.qrSaved())
        assertTrue(files.isFile("/downloads/yunx_donate_qr.b64"))
    }

    @Test
    fun `onboarding steps are platform filtered`() {
        val store = ValidatingSettingsStore(InMemoryKeyValueStorage())
        val android = OnboardingController(store, SettingPlatform.ANDROID)
        assertTrue(android.shouldShow())
        assertTrue(android.steps().any { it.name == "PERMISSION" })
        assertTrue(android.steps().none { it.name == "DESKTOP_TRAY" })
        android.markShown()
        assertFalse(android.shouldShow())
        val windows = OnboardingController(store, SettingPlatform.WINDOWS)
        assertTrue(windows.steps().any { it.name == "DESKTOP_TRAY" })
        assertTrue(windows.steps().none { it.name == "PERMISSION" })
        assertEquals(android.steps().size, android.replay().size)
    }

    @Test
    fun `about info keeps upstream attribution and license`() {
        val info = AboutInfo(version = "1.3.5", platform = "Windows")
        assertEquals("AGPL-3.0-or-later", info.license)
        assertEquals(3, info.upstream.size)
        assertEquals(10, info.supportedPlatforms.size)
        assertEquals(8, info.supportedVideoPlatforms.size)
        assertTrue(AboutAction.values().any { it == AboutAction.DEVELOPER_DEBUG })
    }
}
