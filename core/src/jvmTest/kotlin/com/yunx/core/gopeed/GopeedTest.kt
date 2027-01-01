/*
 * YunX (云析) - Unified shared core, AI-4 gopeed tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.gopeed

import com.yunx.core.download.DownloadSettings
import com.yunx.core.download.DownloadTask
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GopeedTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(120)

    companion object {
        private val sharedClient: OkHttpClient by lazy { OkHttpClient() }
    }

    private fun server(): MockWebServer {
        val s = MockWebServer()
        s.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val data: Any = when {
                    request.method == "POST" && path == "/api/v1/tasks" -> JSONObject().put("id", "t1")
                    request.method == "GET" && path == "/api/v1/tasks" -> org.json.JSONArray().put(
                        JSONObject().put("id", "t1").put("status", "running")
                            .put("progress", JSONObject().put("downloaded", 10).put("length", 100).put("speed", 5))
                    )
                    request.method == "GET" && path == "/api/v1/tasks/t1" -> JSONObject()
                        .put("id", "t1").put("status", "done").put("savePath", "/tmp/t1.bin")
                        .put("meta", JSONObject().put("name", "t1.bin"))
                    request.method == "GET" && path == "/api/v1/tasks/t1/stats" -> JSONObject()
                        .put("connections", org.json.JSONArray().put(JSONObject().put("id", "peer-1")).put(JSONObject().put("id", "peer-2")))
                    request.method == "GET" && path == "/api/v1/info" -> JSONObject().put("version", "1.8.0")
                    else -> JSONObject()
                }
                val env = JSONObject().put("code", 0).put("msg", "ok")
                if (data is JSONObject) env.put("data", data) else env.put("data", data)
                return MockResponse().setResponseCode(200).setBody(env.toString())
            }
        }
        s.start()
        return s
    }

    @Test fun restClientCrudAndPeers() {
        val s = server()
        val base = s.url("/").toString().trimEnd('/')
        val client = GopeedRestClient({ base }, sharedClient)
        val id = client.createTask(GopeedRestClient.CreateTaskRequest(
            url = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
            saveDir = "/tmp/dl", trackers = listOf("udp://tracker.example.org:1337/announce"), connections = 16, label = "9",
        ))
        assertEquals("t1", id)
        val post = s.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/api/v1/tasks", post.path)
        val sent = JSONObject(post.body.readUtf8())
        assertEquals(16, sent.getJSONObject("opts").getJSONObject("extra").getInt("connections"))
        assertEquals("9", sent.getJSONObject("labels").getString("yunxTaskId"))

        val list = client.tasks()
        assertEquals(1, list.size)
        assertEquals(10L, list[0].downloaded)
        assertEquals(100L, list[0].total)

        val task = client.task("t1")
        assertTrue(task.isDone)
        assertEquals("/tmp/t1.bin", task.savePath)
        assertEquals("t1.bin", task.name)
        assertEquals(2, task.connections)

        assertNotNull(client.peers("t1"))
        assertEquals(2, client.peers("t1").size)
        repeat(2) { s.takeRequest(2, java.util.concurrent.TimeUnit.SECONDS) }
        client.pauseTask("t1")
        client.continueTask("t1")
        client.deleteTask("t1")
        val calls = ArrayList<String>()
        repeat(8) {
            val r = s.takeRequest(500, java.util.concurrent.TimeUnit.MILLISECONDS) ?: return@repeat
            calls += "${r.method} ${r.path}"
        }
        assertTrue(calls.toString(), calls.contains("PUT /api/v1/tasks/t1/pause"))
        assertTrue(calls.toString(), calls.contains("PUT /api/v1/tasks/t1/continue"))
        assertTrue(calls.toString(), calls.contains("DELETE /api/v1/tasks/t1"))
        s.shutdown()
    }

    @Test fun engineHostLifecycleAndCreateTaskFor() {
        val s = server()
        val dir = Files.createTempDirectory("gopeed").toFile()
        var running = false
        var startedPort = 0
        val host = object : GopeedHost {
            override fun engineDir(): File = dir
            override fun isInstalled(): Boolean = true
            override fun start(downloadDir: File): Int { running = true; startedPort = s.port; return startedPort }
            override fun stop() { running = false }
            override fun restart(downloadDir: File): Int = start(downloadDir)
            override fun port(): Int = if (running) startedPort else 0
            override fun isRunning(): Boolean = running
        }
        val engine = GopeedEngine(host)
        assertFalse(engine.isRunning())
        val port = engine.ensureStarted(dir, DownloadSettings(gopeedConnections = 8, proxyMode = DownloadSettings.PROXY_DIRECT, dhtEnabled = true))
        assertEquals(s.port, port)
        assertTrue(engine.isRunning())
        val engineId = engine.createTaskFor(
            DownloadTask(id = 3, url = "https://example.com/a.bin", fileName = "a.bin", saveDir = dir.absolutePath, headers = mapOf("Authorization" to "Bearer xx")),
            DownloadSettings(), dir.absolutePath,
        )
        assertEquals("t1", engineId)
        // 跳过 applySettings 产生的配置请求，定位创建任务请求
        var createReq: RecordedRequest? = null
        repeat(6) {
            val r = s.takeRequest(1, java.util.concurrent.TimeUnit.SECONDS) ?: return@repeat
            if (r.method == "POST" && r.path == "/api/v1/tasks") createReq = r
        }
        assertNotNull(createReq)
        val body = JSONObject(createReq!!.body.readUtf8())
        assertEquals("Bearer xx", body.getJSONObject("req").getJSONObject("extra").getJSONObject("header").getString("Authorization"))
        engine.stop()
        assertFalse(engine.isRunning())
        s.shutdown()
    }

    @Test fun kernelProvisionerParsePlanVerifyAndImport() = runBlocking {
        val json = JSONObject()
            .put("tag_name", "v1.8.0")
            .put("assets", org.json.JSONArray().put(
                JSONObject().put("name", "gopeed-web-v1.8.0-windows-amd64.zip")
                    .put("browser_download_url", "https://github.com/GopeedLab/gopeed/releases/download/v1.8.0/gopeed-web-v1.8.0-windows-amd64.zip")
                    .put("size", 123456L)
                    .put("digest", "sha256:" + "a".repeat(64))
            ))
        val plan = GopeedKernelProvisioner.parsePlan(json, "amd64", "https://mirror.example.com/")
        assertEquals("v1.8.0", plan.version)
        assertEquals("gopeed-web-v1.8.0-windows-amd64.zip", plan.assetName)
        assertTrue(plan.url.startsWith("https://mirror.example.com/"))
        assertFalse(plan.fallbackUrl.startsWith("https://mirror.example.com/"))

        val dir = Files.createTempDirectory("kernel").toFile()
        val exeBytes = "fake-gopeed-exe-bytes".toByteArray()
        val zip = File(dir, "kernel.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("gopeed-web-v1.8.0-windows-amd64/gopeed.exe"))
            z.write(exeBytes)
            z.closeEntry()
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(zip.readBytes()).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        assertTrue(GopeedKernelProvisioner.verifySha256(zip, digest))
        assertFalse(GopeedKernelProvisioner.verifySha256(zip, "0".repeat(64)))
        assertTrue(GopeedKernelProvisioner.verifySha256(zip, ""))
        val engineDir = File(dir, "engine")
        val exe = GopeedKernelProvisioner.installFromArchive(zip, engineDir)
        assertEquals("gopeed.exe", exe.name)
        assertTrue(exe.readBytes().contentEquals(exeBytes))
        assertTrue(GopeedKernelProvisioner.isInstalled(engineDir))

        assertTrue(GopeedKernelProvisioner.uninstall(engineDir))
        assertFalse(GopeedKernelProvisioner.isInstalled(engineDir))
        val imported = GopeedKernelProvisioner.importLocal(File(dir, "gopeed.exe").also { it.writeBytes(exeBytes) }, engineDir)
        assertEquals("gopeed.exe", imported.name)
        assertTrue(imported.isFile)
    }

    @Test fun kernelProvisionerRejectsZipWithoutExe() {
        val dir = Files.createTempDirectory("kernel-bad").toFile()
        val zip = File(dir, "bad.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("readme.txt")); z.write("hi".toByteArray()); z.closeEntry()
        }
        val err = runCatching { GopeedKernelProvisioner.installFromArchive(zip, File(dir, "engine")) }.exceptionOrNull()
        assertNotNull(err)
    }
}
