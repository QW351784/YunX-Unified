/*
 * YunX (云析) - Unified shared core, gopeed stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.gopeed

import com.yunx.core.download.DownloadSettings
import com.yunx.core.download.DownloadStatus
import com.yunx.core.download.DownloadTask
import com.yunx.core.p2p.MagnetLink
import com.yunx.core.p2p.TrackerList
import java.io.File

/**
 * Gopeed 进程宿主端口：由平台实现（Windows = AI-2 `GopeedProcessHost`；Android = in-process AAR 适配）。
 */
interface GopeedHost {
    fun engineDir(): File
    fun isInstalled(): Boolean
    fun start(downloadDir: File): Int
    fun stop()
    fun restart(downloadDir: File): Int
    fun port(): Int
    fun isRunning(): Boolean
}

/**
 * Gopeed 引擎门面（第 4 项）：
 * - 进程生命周期与 REST 客户端（[GopeedRestClient]）组合；
 * - 任务 CRUD/暂停继续/删除；运行配置同步（maxRunning / 连接数 / 代理 / DHT / 禁做种）；
 * - 内核官方下载校验 + 本地导入 / 更新 / 重启 / 卸载（调用前先停进程，完成后刷新宿主状态由实现方处理）；
 * - 分流：http(s)/magnet/ed2k/.torrent 全部可作为 Gopeed 任务（torrent 本地文件转 data URL 或磁力）。
 * - 不做种：配置里 `bt.seedKeep=false`，本类也不暴露任何上传/做种入口。
 */
class GopeedEngine(
    private val host: GopeedHost,
    private val clientProvider: (port: Int) -> GopeedRestClient = { port -> GopeedRestClient({ "http://127.0.0.1:$port" }) },
) {
    private var rest: GopeedRestClient? = null
    private var restPort: Int = 0

    @Synchronized
    fun client(): GopeedRestClient {
        val port = host.port()
        if (port <= 0) throw GopeedApiException("Gopeed 引擎未运行")
        val existing = rest
        if (existing != null && restPort == port) return existing
        return clientProvider(port).also { rest = it; restPort = port }
    }

    fun isRunning(): Boolean = host.isRunning() && host.port() > 0
    fun isInstalled(): Boolean = host.isInstalled()

    /** 启动引擎（已运行返回端口），并应用当前运行配置。 */
    fun ensureStarted(downloadDir: File, settings: DownloadSettings): Int {
        val port = if (host.isRunning()) host.port() else host.start(downloadDir)
        applySettings(settings)
        return port
    }

    fun stop() {
        rest = null; restPort = 0
        host.stop()
    }

    fun restart(downloadDir: File, settings: DownloadSettings): Int {
        rest = null; restPort = 0
        val port = host.restart(downloadDir)
        applySettings(settings)
        return port
    }

    /** 把设置同步到 Gopeed 运行配置（maxRunning/连接数/代理/DHT/禁做种）。 */
    fun applySettings(settings: DownloadSettings) {
        val proxyHost = if (settings.proxyMode == DownloadSettings.PROXY_MANUAL) settings.proxyHost.takeIf { it.isNotBlank() } else null
        val proxyPort = if (settings.proxyMode == DownloadSettings.PROXY_MANUAL) settings.proxyPort else 0
        client().applyRuntimeConfig(
            maxRunning = settings.gopeedMaxRunning,
            connections = settings.gopeedConnections,
            proxyHost = proxyHost,
            proxyPort = proxyPort,
            dhtEnabled = settings.dhtEnabled,
        )
    }

    // ---------- 任务 ----------

    /** 为内置任务创建 Gopeed 任务：根据 kind/url 自动识别 http / magnet / ed2k / torrent。 */
    fun createTaskFor(task: DownloadTask, settings: DownloadSettings, saveDir: String): String {
        val trackers = settings.trackers
        val req = when {
            MagnetLink.isMagnet(task.url) || MagnetLink.isEd2k(task.url) -> GopeedRestClient.CreateTaskRequest(
                url = task.url,
                saveDir = saveDir,
                fileName = "",
                trackers = if (MagnetLink.isMagnet(task.url)) trackers else emptyList(),
                connections = settings.gopeedConnections,
                label = task.id.toString(),
            )
            else -> GopeedRestClient.CreateTaskRequest(
                url = task.url,
                saveDir = saveDir,
                fileName = task.fileName,
                headers = task.headers,
                connections = settings.gopeedConnections,
                label = task.id.toString(),
            )
        }
        return client().createTask(req)
    }

    fun status(engineTaskId: String): GopeedTaskView = client().task(engineTaskId)
    fun pause(engineTaskId: String) = client().pauseTask(engineTaskId)
    fun resume(engineTaskId: String) = client().continueTask(engineTaskId)
    fun delete(engineTaskId: String) = client().deleteTask(engineTaskId)
    fun connections(engineTaskId: String): Int? = client().taskConnections(engineTaskId)

    /** Gopeed 状态 → 统一任务状态。 */
    fun mapStatus(view: GopeedTaskView): Int = when {
        view.isDone -> DownloadStatus.COMPLETED
        view.isError -> DownloadStatus.FAILED
        view.isPaused -> DownloadStatus.PAUSED
        view.status.equals("running", true) -> DownloadStatus.RUNNING
        else -> DownloadStatus.QUEUED
    }

    // ---------- 内核供给（下载/本地导入/更新/停止/卸载） ----------

    fun resolvePlan(releaseJson: org.json.JSONObject, mirrorPrefix: String? = null): GopeedKernelProvisioner.Plan =
        GopeedKernelProvisioner.parsePlan(releaseJson, mirrorPrefix = mirrorPrefix)

    suspend fun installFromDownload(
        plan: GopeedKernelProvisioner.Plan,
        httpClient: okhttp3.OkHttpClient,
        onProgress: (GopeedKernelProvisioner.Progress) -> Unit = {},
    ): File {
        // 运行中的 exe 在 Windows 上无法覆盖：先停
        if (host.isRunning()) stop()
        return GopeedKernelProvisioner.downloadAndInstall(plan, host.engineDir(), httpClient, onProgress)
    }

    fun importLocal(file: File): File {
        if (host.isRunning()) stop()
        return GopeedKernelProvisioner.importLocal(file, host.engineDir())
    }

    fun uninstall(): Boolean {
        if (host.isRunning()) stop()
        rest = null; restPort = 0
        return GopeedKernelProvisioner.uninstall(host.engineDir())
    }

    /** 更新内核：等同重新下载安装（覆盖 exe）。 */
    suspend fun update(
        plan: GopeedKernelProvisioner.Plan,
        httpClient: okhttp3.OkHttpClient,
        onProgress: (GopeedKernelProvisioner.Progress) -> Unit = {},
    ): File = installFromDownload(plan, httpClient, onProgress)
}
