/*
 * YunX (云析) - Unified shared core, AI-4 download tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import com.yunx.core.api.DashTracks
import com.yunx.core.api.DirectDownloadLink
import com.yunx.core.api.DownloadRequest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.security.MessageDigest

class DownloadCoreTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(120)

    companion object {
        private val sharedClient: OkHttpClient by lazy { OkHttpClient() }
    }

    private fun tempDir(): File = Files.createTempDirectory("yunx-dl-test").toFile()

    private fun payload(size: Int): ByteArray = ByteArray(size) { ((it * 7 + it / 251) % 256).toByte() }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun rangeDispatcher(content: ByteArray): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val range = request.getHeader("Range")
            if (range == null) {
                return MockResponse().setResponseCode(200)
                    .addHeader("Accept-Ranges", "bytes")
                    .addHeader("Content-Disposition", "attachment; filename=\"demo.bin\"")
                    .setBody(Buffer().write(content))
            }
            val m = Regex("bytes=(\\d+)-(\\d*)").matchEntire(range) ?: return MockResponse().setResponseCode(416)
            val start = m.groupValues[1].toInt()
            val end = m.groupValues[2].toIntOrNull()?.coerceAtMost(content.size - 1) ?: (content.size - 1)
            val slice = content.copyOfRange(start, end + 1)
            return MockResponse().setResponseCode(206)
                .addHeader("Content-Range", "bytes $start-$end/${content.size}")
                .addHeader("Accept-Ranges", "bytes")
                .setBody(Buffer().write(slice))
        }
    }

    @Test fun chunkDownloaderMultiChunkAndSha256() = runBlocking {
        val content = payload(2 * 1024 * 1024 + 123)
        val server = MockWebServer()
        server.dispatcher = rangeDispatcher(content)
        server.start()
        val dir = tempDir()
        val target = File(dir, "target.bin")
        val cfg = DownloadRuntimeConfig(threads = 4, chunkSizeBytes = 256 * 1024, readBufferBytes = 32 * 1024, http2Enabled = false)
        val outcome = ChunkDownloader({ sharedClient }).download(
            taskId = 1L, url = server.url("/file.bin").toString(), targetFile = target, config = cfg,
            expectedSha256 = sha256(content),
        )
        assertTrue("outcome=$outcome", outcome is DownloadOutcome.Completed)
        assertEquals(content.size.toLong(), target.length())
        assertTrue(content.contentEquals(target.readBytes()))
        server.shutdown()
    }

    @Test fun chunkDownloaderSingleStreamWhenNoRange() = runBlocking {
        val content = payload(300 * 1024)
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {

                return if (request.method == "HEAD") {
                    MockResponse().setResponseCode(200).addHeader("Content-Length", content.size.toString())
                } else {
                    MockResponse().setResponseCode(200).setBody(Buffer().write(content))
                }
            }
        }
        server.start()
        val target = File(tempDir(), "single.bin")
        val outcome = ChunkDownloader({ sharedClient }).download(
            taskId = 2L, url = server.url("/plain").toString(), targetFile = target,
            config = DownloadRuntimeConfig(threads = 4, http2Enabled = false), knownRangeSupported = false,
        )
        assertTrue(outcome is DownloadOutcome.Completed)
        assertTrue(content.contentEquals(target.readBytes()))
        server.shutdown()
    }

    @Test fun probeDetectsRangeAndFileName() = runBlocking {
        val content = payload(100_000)
        val server = MockWebServer()
        server.dispatcher = rangeDispatcher(content)
        server.start()
        val probe = ChunkDownloader({ sharedClient }).probe(server.url("/a").toString())
        assertEquals(content.size.toLong(), probe.totalSize)
        assertTrue(probe.rangeSupported)
        assertEquals("demo.bin", probe.suggestedName)
        server.shutdown()
    }

    @Test fun rangePolicyParsesContentRangeAndRetryDelay() {
        val cr = HttpRangePolicy.parse("bytes 10-19/100")
        assertNotNull(cr)
        assertEquals(10L, cr!!.start)
        assertEquals(19L, cr.end)
        assertEquals(100L, cr.total)
        assertNull(HttpRangePolicy.parse("garbage"))
        assertTrue(HttpRangePolicy.retryDelayMs(0) > 0)
        assertTrue(HttpRangePolicy.retryDelayMs(5) >= HttpRangePolicy.retryDelayMs(0))
    }

    @Test fun pathPolicyBlocksTraversalAndSanitizes() {
        assertNull(DownloadPathPolicy.sanitize("../etc/passwd"))
        assertNull(DownloadPathPolicy.sanitize("/abs/path"))
        assertNull(DownloadPathPolicy.sanitize("a/./b"))
        val safe = DownloadPathPolicy.sanitize("dir/sub/a:b.mp4")
        assertNotNull(safe)
        assertEquals("dir/sub", safe!!.relativeDirectory)
        assertEquals("a_b.mp4", safe.fileName)
        assertEquals("CON_", DownloadPathPolicy.sanitizeName("CON"))
        assertTrue(DownloadPathPolicy.sanitizeName("x".repeat(300)).length <= 120)
    }

    @Test fun settingsDefaultsAndClamp() {
        val store = MemoryKeyValueStore(mapOf(
            "downloadThreads" to "9999",
            "maxConcurrentDownloads" to "0",
            "readBufferKb" to "1",
            "speedLimitKbps" to "-5",
            "downloadEngine" to "invalid",
            "proxyMode" to "bogus",
        ))
        val s = DownloadSettings.from(store)
        assertEquals(512, s.threads)
        assertEquals(1, s.maxConcurrent)
        assertEquals(16, s.readBufferKb)
        assertEquals(0, s.speedLimitKbps)
        assertEquals(DownloadEngineKind.BUILTIN, s.engine)
        assertEquals(DownloadSettings.PROXY_DIRECT, s.proxyMode)
        s.copy(threads = 8, platformThreads = mapOf("bilibili" to 16), downloadDir = "/tmp/x").writeTo(store)
        val s2 = DownloadSettings.from(store)
        assertEquals(8, s2.threads)
        assertEquals(16, s2.threadsFor("BILIBILI"))
        assertEquals(8, s2.threadsFor("other"))
        assertEquals("/tmp/x", s2.downloadDir)
    }

    @Test fun debugLogRedactsSecrets() {
        val line = DownloadDebugLog.redactLine("Authorization: Bearer abcdefghijklmnop Cookie: SESSDATA=secret123 https://x/y?token=zzz&a=1")
        assertFalse(line.contains("secret123"))
        assertFalse(line.contains("abcdefghijklmnop"))
        assertFalse(line.contains("token=zzz"))
        DownloadDebugLog.setEnabled(true)
        DownloadDebugLog.record(7L, "请求", "Cookie: SESSDATA=xyz; Authorization: Bearer qwertyuiop")
        val entries = DownloadDebugLog.entries(7L)
        assertEquals(1, entries.size)
        assertFalse(entries[0].contains("xyz"))
        assertFalse(entries[0].contains("qwertyuiop"))
        val task = DownloadTask(id = 7L, url = "https://a/b?token=secret", fileName = "f.bin", saveDir = "/tmp")
        val text = DownloadDebugLog.buildExportText(task)
        assertFalse(text.contains("token=secret"))
        DownloadDebugLog.setEnabled(false)
        assertTrue(DownloadDebugLog.entries(7L).isEmpty())
    }

    @Test fun groupingByFolderAndRoot() {
        val tasks = listOf(
            DownloadTask(id = 1, url = "u", fileName = "folder/a.mp4", saveDir = "/root", createdAt = 5),
            DownloadTask(id = 2, url = "u", fileName = "folder/b.mp4", saveDir = "/root", createdAt = 9),
            DownloadTask(id = 3, url = "u", fileName = "solo.mp4", saveDir = "/root", createdAt = 3),
            DownloadTask(id = 4, url = "u", fileName = "folder/c.mp4", saveDir = "/other", createdAt = 7),
        )
        val rows = DownloadListLayout.rows(tasks, globalSaveRoot = "/root", collapsedGroupIds = emptySet(), timeMix = false)
        assertTrue(rows.any { it is DownloadListRow.RootTask && it.task.id == 3L })
        val headers = rows.filterIsInstance<DownloadListRow.FolderHeader>()
        assertEquals(2, headers.size)
        assertTrue(headers.any { it.tasks.size == 2 })
        val childRows = rows.filterIsInstance<DownloadListRow.FolderChild>()
        assertEquals(3, childRows.size)
        val key = DownloadGrouping.groupKey(tasks[0], "/root")
        val collapsed = DownloadListLayout.rows(tasks, "/root", collapsedGroupIds = setOf(DownloadListLayout.groupId(key.first, key.second)))
        assertTrue(collapsed.none { it is DownloadListRow.FolderChild && it.task.id == 1L })
    }

    @Test fun pipelineMultiAccountCreatesPerAccountTasks() {
        val link = DirectDownloadLink(url = "https://cdn/a.zip", fileName = "a.zip", platform = "quark", sourceKind = "direct")
        val two = listOf(
            link.copy(metadata = mapOf("accountId" to "acc1", "accountName" to "甲")),
            link.copy(metadata = mapOf("accountId" to "acc2", "accountName" to "乙")),
        )
        val settings = DownloadSettings(multiAccountEnabled = true, detailedFileNaming = true)
        val req = DownloadRequest(links = two, platform = "quark")
        assertEquals(1, DirectLinkPipeline.buildTasks(req, settings, "/downloads", confirmed = false).size)
        val built = DirectLinkPipeline.buildTasks(req, settings, "/downloads", confirmed = true)
        assertEquals(2, built.size)
        assertTrue(built.all { it.fileName.contains("a") && it.fileName.endsWith(".zip") })
        assertTrue(built[0].fileName != built[1].fileName)
    }

    @Test fun pipelineDashAudioOnlyMotionKinds() {
        val link = DirectDownloadLink(url = "https://cdn/v.mp4", fileName = "v.mp4", platform = "bilibili", sourceKind = "direct")
        val settings = DownloadSettings()
        val dash = DirectLinkPipeline.buildTasks(
            DownloadRequest(links = listOf(link), platform = "bilibili",
                dashTracks = DashTracks(videoUrl = "https://cdn/v.m4s", audioUrl = "https://cdn/a.m4s", quality = "1080P")),
            settings, "/d", confirmed = true,
        )
        assertEquals("dash", dash.single().kind)
        assertEquals("https://cdn/a.m4s", dash.single().dashAudioUrl)
        val audio = DirectLinkPipeline.buildTasks(
            DownloadRequest(links = listOf(link.copy(fileName = "song.mp4")), audioOnly = true),
            settings, "/d", confirmed = true,
        )
        assertEquals("audio", audio.single().kind)
        val motion = DirectLinkPipeline.buildTasks(
            DownloadRequest(links = listOf(link.copy(fileName = "live.jpg")), motionUrl = "https://cdn/live.mp4"),
            settings, "/d", confirmed = true,
        )
        assertEquals("motion", motion.single().kind)
        assertEquals("https://cdn/live.mp4", motion.single().motionUrl)
        val hls = DirectLinkPipeline.buildTasks(
            DownloadRequest(links = listOf(link.copy(url = "https://cdn/x.m3u8", fileName = "x.m3u8"))),
            settings, "/d", confirmed = true,
        )
        assertEquals("hls", hls.single().kind)
    }

    @Test fun pastedLinkParsing() {
        val link = DirectLinkPipeline.fromPastedLink("https://example.com/path/video.mp4?token=abc")
        assertEquals("video.mp4", link.fileName)
        assertEquals("https://example.com/path/video.mp4?token=abc", link.url)
    }

    @Test fun directPartManifestPlanDoneAndHashRange() {
        val dir = tempDir()
        val part = File(dir, "data.part")
        val content = ByteArray(256 * 1024) { i -> (i % 251).toByte() }
        RandomAccessFile(part, "rw").use { it.write(content) }
        val plan = DirectPartManifest.planFor(content.size.toLong(), 128 * 1024L)
        assertEquals(2, plan.chunkCount)
        assertEquals(128 * 1024L, plan.chunkSize)
        assertTrue(DirectPartManifest.writePlan(part, plan))
        assertEquals(plan, DirectPartManifest.readPlan(part))
        val h0 = DirectPartManifest.hashRange(part, 0, 128 * 1024L)
        assertNotNull(h0)
        assertEquals(sha256(content.copyOfRange(0, 128 * 1024)), h0)
        assertTrue(DirectPartManifest.hashRange(part, 0, content.size.toLong())!! != h0)
        DirectPartManifest.appendDone(part, 0, h0!!)
        assertTrue(DirectPartManifest.readDone(part).containsKey(0))
        val valid = DirectPartManifest.verifyDone(part, plan, DirectPartManifest.readDone(part))
        assertEquals(setOf(0), valid)
        DirectPartManifest.rewriteDone(part, mapOf(0 to "0".repeat(64)))
        assertTrue(DirectPartManifest.verifyDone(part, plan, DirectPartManifest.readDone(part)).isEmpty())
    }
}
