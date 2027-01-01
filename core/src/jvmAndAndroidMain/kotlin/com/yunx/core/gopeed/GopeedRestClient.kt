/*
 * YunX (云析) - Unified shared core, gopeed stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.gopeed

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** Gopeed 任务状态快照（字段与 Gopeed `/api/v1/tasks/{id}` 对齐）。 */
data class GopeedTaskView(
    val id: String,
    val status: String,
    val downloaded: Long,
    val total: Long,
    val speed: Long,
    val name: String = "",
    val savePath: String = "",
    val connections: Int = -1,
    val error: String = "",
) {
    val isDone: Boolean get() = status.equals("done", true)
    val isError: Boolean get() = status.equals("error", true)
    val isPaused: Boolean get() = status.equals("pause", true)
}

/**
 * Gopeed 本地 REST 客户端（127.0.0.1:<端口>）：
 * - 无鉴权（AI-2 启动宿主时不传 `-p` 密码），必须绕开系统代理（`Proxy.NO_PROXY`）；
 * - 响应信封 `{code,msg,data}`，code != 0 抛 [GopeedApiException]；
 * - 任务：创建（HTTP 直链 / 磁力 / torrent / ed2k）、状态查询、暂停/继续/删除、真实连接数（stats.connections）、
 *   peer 概览（stats 的 snapshot/runtime）；
 * - 配置：`GET/PUT /api/v1/config`，同步 maxRunning / 代理 / 连接数，**强制不做种**（`seedKeep=false` 且
 *   `enableUpload=false`，只下载不上传做种）。
 */
class GopeedRestClient(
    private val baseUrlProvider: () -> String = { "http://127.0.0.1:0" },
    private val client: OkHttpClient = defaultClient(),
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun base(): String = baseUrlProvider().trimEnd('/')

    // ---------- 基础请求 ----------

    private fun requestEnvelope(method: String, path: String, body: String? = null): JSONObject {
        val url = base() + path
        val builder = Request.Builder().url(url)
        when (method.uppercase()) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            else -> builder.method(method.uppercase(), (body ?: "{}").toRequestBody(jsonType))
        }
        client.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw GopeedApiException("Gopeed HTTP ${resp.code}: ${text.take(200)}")
            val obj = runCatching { JSONObject(text) }.getOrElse { throw GopeedApiException("Gopeed 响应不是 JSON") }
            val code = obj.optInt("code", 0)
            if (code != 0) throw GopeedApiException("Gopeed 错误 code=$code msg=${obj.optString("msg")}")
            if (obj.isNull("data")) return JSONObject()
            return obj.opt("data") as? JSONObject ?: JSONObject()
        }
    }

    private fun get(path: String): JSONObject = requestEnvelope("GET", path)
    private fun post(path: String, body: JSONObject): JSONObject = requestEnvelope("POST", path, body.toString())
    private fun put(path: String, body: JSONObject? = null): JSONObject = requestEnvelope("PUT", path, body?.toString())
    private fun delete(path: String): JSONObject = requestEnvelope("DELETE", path)

    // ---------- 基础信息 ----------

    /** `GET /api/v1/info`：引擎版本等。 */
    fun info(): JSONObject = get("/api/v1/info")

    fun version(): String = info().optString("version")

    // ---------- 任务 CRUD ----------

    data class CreateTaskRequest(
        val url: String,
        val saveDir: String,
        val fileName: String = "",
        val headers: Map<String, String> = emptyMap(),
        val trackers: List<String> = emptyList(),
        val connections: Int? = null,
        val label: String = "",
        /** 仅 Windows 内核：保存为自定义文件名时会先写 .gitkeep 占位（Gopeed 字段） */
        val extraTorrent: Boolean = false,
    )

    /**
     * 创建任务：`POST /api/v1/tasks` → 返回引擎任务 id。
     * 请求体兼容 gopeed 上游协议：
     * ```
     * { "req": { "url": ..., "extra": { "header": {...}, "trackers": [...] } },
     *   "opts": { "path": saveDir, "name": fileName, "extra": { "connections": n } },
     *   "labels": { "yunxTaskId": label } }
     * ```
     */
    fun createTask(req: CreateTaskRequest): String {
        val extra = JSONObject()
        if (req.headers.isNotEmpty()) {
            val h = JSONObject()
            req.headers.forEach { (k, v) -> h.put(k, v) }
            extra.put("header", h)
        }
        if (req.trackers.isNotEmpty()) extra.put("trackers", JSONArray(req.trackers))
        val reqObj = JSONObject().put("url", req.url)
        if (extra.length() > 0) reqObj.put("extra", extra)
        val opts = JSONObject().put("path", req.saveDir)
        if (req.fileName.isNotBlank()) opts.put("name", req.fileName)
        val optsExtra = JSONObject()
        if (req.connections != null) optsExtra.put("connections", req.connections.coerceIn(1, 512))
        if (req.extraTorrent) optsExtra.put("torrent", JSONObject().put("onlyFiles", JSONArray()))
        if (optsExtra.length() > 0) opts.put("extra", optsExtra)
        val labels = JSONObject()
        if (req.label.isNotBlank()) labels.put("yunxTaskId", req.label)
        val body = JSONObject().put("req", reqObj).put("opts", opts)
        if (labels.length() > 0) body.put("labels", labels)
        val data = post("/api/v1/tasks", body)
        // 不同版本可能返回字符串 id 或对象 {id:...}
        val id = data.optString("id").ifBlank { data.optJSONObject("task")?.optString("id").orEmpty() }
        if (id.isBlank()) throw GopeedApiException("Gopeed 创建任务未返回 id")
        return id
    }

    private fun parseTask(id: String, data: JSONObject): GopeedTaskView {
        val status = data.optString("status")
        val progress = data.optJSONObject("progress")
        val downloaded = progress?.optLong("downloaded") ?: data.optLong("downloaded")
        val total = progress?.optLong("length") ?: data.optLong("total")
        val speed = progress?.optLong("speed") ?: data.optLong("speed")
        val name = data.optString("name").ifBlank { data.optJSONObject("meta")?.optString("name").orEmpty() }
        val savePath = data.optString("savePath")
        val error = data.optString("error")
        return GopeedTaskView(id, status, downloaded, total, speed, name, savePath, error = error)
    }

    /** `GET /api/v1/tasks/{id}`。 */
    fun task(id: String): GopeedTaskView = parseTask(id, get("/api/v1/tasks/$id"))
        .let { v -> v.copy(connections = runCatching { taskConnections(id) }.getOrNull() ?: -1) }

    /** `GET /api/v1/tasks/{id}/stats` 的真实连接数（`connections` 数组长度）。 */
    fun taskConnections(id: String): Int? = runCatching {
        val stats = get("/api/v1/tasks/$id/stats")
        stats.optJSONArray("connections")?.length()
            ?: stats.optJSONObject("runtime")?.optJSONArray("connections")?.length()
    }.getOrNull()

    /** peer 概览（stats.snapshot / runtime 中的 peers；不存在返回空）。 */
    fun peers(id: String): List<JSONObject> = runCatching {
        val stats = get("/api/v1/tasks/$id/stats")
        val array = stats.optJSONArray("connections")
            ?: stats.optJSONObject("runtime")?.optJSONArray("connections")
            ?: return emptyList()
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }.getOrDefault(emptyList())

    /** 列出全部任务（`GET /api/v1/tasks`；data 可能是数组或 `{tasks:[...]}`）。 */
    fun tasks(): List<GopeedTaskView> {
        val url = base() + "/api/v1/tasks"
        client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
            if (!resp.isSuccessful) throw GopeedApiException("Gopeed HTTP ${resp.code}")
            val text = resp.body?.string().orEmpty()
            val env = JSONObject(text)
            if (env.optInt("code", 0) != 0) throw GopeedApiException("Gopeed 错误 code=${env.optInt("code")}")
            val data = env.opt("data")
            val arr = when (data) {
                is JSONArray -> data
                is JSONObject -> data.optJSONArray("tasks") ?: data.optJSONArray("list") ?: JSONArray()
                else -> JSONArray()
            }
            return (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id").ifBlank { return@mapNotNull null }
                parseTask(id, obj)
            }
        }
    }

    fun pauseTask(id: String) { put("/api/v1/tasks/$id/pause") }
    fun continueTask(id: String) { put("/api/v1/tasks/$id/continue") }
    fun deleteTask(id: String) { delete("/api/v1/tasks/$id") }

    // ---------- 配置 ----------

    /** `GET /api/v1/config`。 */
    fun config(): JSONObject = get("/api/v1/config")

    /** `PUT /api/v1/config` 全量写回。 */
    fun putConfig(config: JSONObject) { put("/api/v1/config", config) }

    /**
     * 同步运行配置：maxRunning、BT 连接数、代理、DHT 与「禁止做种」。
     * 保留引擎返回的其它配置字段（只改我们负责的键）。
     * @return 生效后的 maxRunning
     */
    fun applyRuntimeConfig(
        maxRunning: Int,
        connections: Int,
        proxyHost: String? = null,
        proxyPort: Int = 0,
        dhtEnabled: Boolean = true,
    ): Int {
        val cfg = config()
        val max = maxRunning.coerceIn(1, 64)
        cfg.put("maxRunning", max)
        val bt = cfg.optJSONObject("bt") ?: JSONObject().also { cfg.put("bt", it) }
        // ★ 不做种：关闭上传做种、保留种子文件不关（只是不参与上传）；下载连接数按设置同步
        bt.put("seedKeep", false)
        bt.put("connections", connections.coerceIn(1, 512))
        bt.put("dht", dhtEnabled)
        val proxy = cfg.optJSONObject("proxy") ?: JSONObject().also { cfg.put("proxy", it) }
        if (!proxyHost.isNullOrBlank() && proxyPort in 1..65535) {
            proxy.put("enable", true)
            proxy.put("network", "tcp")
            proxy.put("addr", "$proxyHost:$proxyPort")
        } else {
            proxy.put("enable", false)
        }
        putConfig(cfg)
        return max
    }

    companion object {
        /** 本地回环客户端：绕开代理、短超时（本地请求不应被系统代理劫持）。 */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}

class GopeedApiException(message: String) : IOException(message)
