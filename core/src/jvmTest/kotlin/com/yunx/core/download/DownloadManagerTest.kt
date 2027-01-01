/*
 * YunX (云析) - Unified shared core, AI-4 manager tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import com.yunx.core.api.DashTracks
import com.yunx.core.api.DirectDownloadLink
import com.yunx.core.api.DownloadRequest
import kotlinx.coroutines.delay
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.File
import java.nio.file.Files

class DownloadManagerTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(120)

    private fun dir(): File = Files.createTempDirectory("yunx-mgr").toFile()

    companion object {
        private val sharedClient: OkHttpClient by lazy { OkHttpClient() }
    }

    private fun bytes(size: Int, seed: Int = 1): ByteArray = ByteArray(size) { ((it * (seed + 3) + it / 17) % 256).toByte() }

    private fun serving(map: Map<String, ByteArray>): MockWebServer {
        val s = MockWebServer()
        s.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().substringBefore('?')
                val data = map[path] ?: return MockResponse().setResponseCode(404)
                val range = request.getHeader("Range")
                if (range != null) {
                    val m = Regex("bytes=(\\d+)-(\\d*)").matchEntire(range)
                    if (m != null) {
                        val start = m.groupValues[1].toInt()
                        val end = m.groupValues[2].toIntOrNull()?.coerceAtMost(data.size - 1) ?: (data.size - 1)
                        return MockResponse().setResponseCode(206)
                            .addHeader("Content-Range", "bytes $start-$end/${data.size}")
                            .addHeader("Accept-Ranges", "bytes")
                            .setBody(Buffer().write(data.copyOfRange(start, end + 1)))
                    }
                }
                return MockResponse().setResponseCode(200).addHeader("Accept-Ranges", "bytes").setBody(Buffer().write(data))
            }
        }
        s.start()
        return s
    }

    private fun manager(saveDir: File, store: DownloadTaskStore = InMemoryDownloadTaskStore(), pp: DownloadPostProcessor? = null, settings: DownloadSettings = DownloadSettings(threads = 2, maxConcurrent = 2)): DownloadManager =
        DownloadManager(
            settingsProvider = { settings },
            saveDirProvider = { saveDir.absolutePath },
            store = store,
            chunkDownloader = ChunkDownloader({ sharedClient }),
            hlsDownloader = HlsDownloader(),
            postProcessor = pp,
        )

    private suspend fun awaitTask(m: DownloadManager, id: Long, status: Int, timeoutMs: Long = 20_000): DownloadTask {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            m.tasks.value.firstOrNull { it.id == id && it.status == status }?.let { return it }
            delay(50)
        }
        error("task $id 未在 ${timeoutMs}ms 内变为状态 $status，当前=${m.tasks.value.map { "${it.id}:${it.status}:${it.errorMsg}" }}")
    }

    @Test fun enqueueDirectDownloadCompletes() = runBlocking {
        val content = bytes(300 * 1024)
        val server = serving(mapOf("/a.bin" to content))
        val saveDir = dir()
        val m = manager(saveDir)
        val task = m.enqueuePastedLink(server.url("/a.bin").toString())
        val done = awaitTask(m, task.id, DownloadStatus.COMPLETED)
        assertEquals("a.bin", done.fileName)
        val file = File(done.savePath)
        assertTrue(file.isFile)
        assertTrue(content.contentEquals(file.readBytes()))
        assertEquals(content.size.toLong(), done.totalSize)
        server.shutdown()
        m.shutdown()
    }

    @Test fun removeWithPartialsCleansTask() = runBlocking {
        val content = bytes(100_000)
        val server = serving(mapOf("/b.bin" to content))
        val saveDir = dir()
        val m = manager(saveDir)
        val task = m.enqueuePastedLink(server.url("/b.bin").toString())
        val done = awaitTask(m, task.id, DownloadStatus.COMPLETED)
        assertTrue(File(done.savePath).isFile)
        m.removeWithPartials(task.id)
        assertTrue(m.tasks.value.none { it.id == task.id })
        // 已完成文件默认保留，仅移除任务记录
        assertTrue(File(done.savePath).isFile)
        server.shutdown()
        m.shutdown()
    }

    @Test fun dashMergeCallsPostProcessorAndProducesMergedFile() = runBlocking {
        val video = bytes(180 * 1024, 2)
        val audio = bytes(90 * 1024, 5)
        val server = serving(mapOf("/v.m4s" to video, "/a.m4s" to audio))
        val saveDir = dir()
        var muxCalled = false
        val pp = object : DownloadPostProcessor {
            override suspend fun muxDash(video: File, audio: File, out: File): Boolean {
                muxCalled = true
                out.writeBytes(video.readBytes() + audio.readBytes())
                return true
            }
        }
        val m = manager(saveDir, pp = pp)
        val link = DirectDownloadLink(url = server.url("/v.m4s").toString(), fileName = "标题.mp4", platform = "bilibili", sourceKind = "direct")
        val tasks = m.enqueue(DownloadRequest(
            links = listOf(link), platform = "bilibili",
            dashTracks = DashTracks(videoUrl = link.url, audioUrl = server.url("/a.m4s").toString(), quality = "1080P"),
        ), confirmed = true)
        assertEquals("dash", tasks.single().kind)
        val done = awaitTask(m, tasks.single().id, DownloadStatus.COMPLETED, 25_000)
        assertTrue(muxCalled)
        val out = File(done.savePath)
        assertTrue(out.isFile)
        assertEquals((video.size + audio.size).toLong(), out.length())
        server.shutdown()
        m.shutdown()
    }

    @Test fun audioExtractAndMotionPipeline() = runBlocking {
        val content = bytes(60 * 1024)
        val server = serving(mapOf("/video.mp4" to content, "/still.jpg" to ByteArray(20) { 1 }))
        val saveDir = dir()
        val pp = object : DownloadPostProcessor {
            override suspend fun extractAudio(input: File, out: File): Boolean {
                out.writeBytes(input.readBytes()); return true
            }
        }
        val m = manager(saveDir, pp = pp)
        val audioTask = m.enqueue(DownloadRequest(
            links = listOf(DirectDownloadLink(url = server.url("/video.mp4").toString(), fileName = "song.mp4", platform = "douyin", sourceKind = "direct")),
            audioOnly = true,
        ), confirmed = true).single()
        assertEquals("audio", audioTask.kind)
        val audioDone = awaitTask(m, audioTask.id, DownloadStatus.COMPLETED)
        assertTrue(audioDone.savePath.endsWith(".m4a"))
        assertTrue(File(audioDone.savePath).isFile)
        server.shutdown()
        m.shutdown()
    }

    @Test fun storePersistsAndRecoversRunningAsPaused() = runBlocking {
        val saveDir = dir()
        val store = InMemoryDownloadTaskStore()
        store.save(DownloadTask(id = 11, url = "https://x/y", fileName = "y.bin", saveDir = saveDir.absolutePath, status = DownloadStatus.RUNNING))
        store.save(DownloadTask(id = 12, url = "https://x/z", fileName = "z.bin", saveDir = saveDir.absolutePath, status = DownloadStatus.COMPLETED, savePath = "/tmp/z"))
        val m = manager(saveDir, store = store)
        assertEquals(2, m.tasks.value.size)
        assertEquals(DownloadStatus.PAUSED, m.tasks.value.first { it.id == 11L }.status)
        assertEquals(DownloadStatus.COMPLETED, m.tasks.value.first { it.id == 12L }.status)
        m.clearFinished()
        assertEquals(listOf(11L), m.tasks.value.map { it.id })
        m.shutdown()
    }

    @Test fun invalidRequestsRejected() {
        val m = manager(dir())
        val err = runCatching { m.enqueueP2p("not-a-p2p-input") }.exceptionOrNull()
        assertNotNull(err)
        val err2 = runCatching { m.enqueuePastedLink("   ") }.exceptionOrNull()
        assertNotNull(err2)
        m.shutdown()
    }
}
