// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-4：Windows 桌面下载服务装配（设置桥接、任务持久化、FFmpeg 后处理、Gopeed 进程宿主适配）。
package com.yunx.desktop.features.download

import com.yunx.core.download.ChunkDownloader
import com.yunx.core.download.DownloadDebugLog
import com.yunx.core.download.DownloadManager
import com.yunx.core.download.DownloadPostProcessor
import com.yunx.core.download.DownloadSettingKeys
import com.yunx.core.download.DownloadSettings
import com.yunx.core.download.DownloadTask
import com.yunx.core.download.DownloadTaskStore
import com.yunx.core.download.HlsDownloader
import com.yunx.core.download.KeyValueStore
import com.yunx.core.gopeed.GopeedEngine
import com.yunx.core.gopeed.GopeedHost
import com.yunx.desktop.features.desktop.preview.FfplayManager
import com.yunx.desktop.platform.PlatformContext
import com.yunx.desktop.platform.fs.DesktopActions
import com.yunx.desktop.platform.prefs.SettingsBridge
import com.yunx.desktop.platform.proc.GopeedProcessHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/** 设置桥适配：把 AI-5/桌面 SettingsBridge 暴露为 core 的 [KeyValueStore]。 */
object DesktopDownloadSettingsStore : KeyValueStore {
    override fun getString(key: String): String? = SettingsBridge.getString(key)
    override fun putString(key: String, value: String) = SettingsBridge.putString(key, value)
}

/** 文件持久化任务库：一行一任务，字段用 URL 编码避免分隔符冲突；不落盘 headers（含 Token/Cookie）。 */
class DesktopDownloadTaskStore(
    private val file: File = File(PlatformContext.dataDir, "download_tasks.tsv"),
) : DownloadTaskStore {
    private val lock = Any()

    override fun loadAll(): List<DownloadTask> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines().mapNotNull { parseLine(it) }
        }.getOrDefault(emptyList())
    }

    override fun save(task: DownloadTask) = synchronized(lock) {
        val list = loadAll().filter { it.id != task.id } + task
        write(list)
    }

    override fun delete(taskId: Long) = synchronized(lock) {
        write(loadAll().filter { it.id != taskId })
    }

    override fun clearFinished() = synchronized(lock) {
        write(loadAll().filter { !it.isFinished })
    }

    private fun write(list: List<DownloadTask>) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(list.joinToString("\n") { encodeLine(it) })
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        }
    }

    private fun encodeLine(t: DownloadTask): String = listOf(
        t.id.toString(), enc(t.url), enc(t.fileName), enc(t.saveDir), enc(t.platform), enc(t.sourceKind),
        t.status.toString(), t.totalSize.toString(), t.downloadedSize.toString(), enc(t.kind),
        enc(t.engine), enc(t.engineTaskId), enc(t.savePath), t.createdAt.toString(), t.updatedAt.toString(),
        t.chunkCount.toString(), t.doneChunks.toString(), enc(t.errorMsg.take(256)), t.retryCount.toString(),
    ).joinToString("\t")

    private fun parseLine(line: String): DownloadTask? {
        if (line.isBlank()) return null
        val p = line.split("\t")
        if (p.size < 19) return null
        return DownloadTask(
            id = p[0].toLongOrNull() ?: return null,
            url = dec(p[1]), fileName = dec(p[2]), saveDir = dec(p[3]), platform = dec(p[4]), sourceKind = dec(p[5]),
            status = p[6].toIntOrNull() ?: 0, totalSize = p[7].toLongOrNull() ?: -1L,
            downloadedSize = p[8].toLongOrNull() ?: -1L, kind = dec(p[9]), engine = dec(p[10]),
            engineTaskId = dec(p[11]), savePath = dec(p[12]), createdAt = p[13].toLongOrNull() ?: 0L,
            updatedAt = p[14].toLongOrNull() ?: 0L, chunkCount = p[15].toIntOrNull() ?: 0,
            doneChunks = p[16].toIntOrNull() ?: 0, errorMsg = dec(p[17]), retryCount = p[18].toIntOrNull() ?: 0,
        )
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
}

/** Gopeed 进程宿主适配：复用 AI-2 [GopeedProcessHost] 的 exe 子进程生命周期。 */
object DesktopGopeedHost : GopeedHost {
    override fun engineDir(): File = GopeedProcessHost.engineDir()
    override fun isInstalled(): Boolean = GopeedProcessHost.isInstalled()
    override fun start(downloadDir: File): Int = GopeedProcessHost.start(downloadDir)
    override fun stop() = GopeedProcessHost.stop()
    override fun restart(downloadDir: File): Int = GopeedProcessHost.restart(downloadDir)
    override fun port(): Int = GopeedProcessHost.port
    override fun isRunning(): Boolean = GopeedProcessHost.state.value == GopeedProcessHost.State.RUNNING

    fun syncInstalledState() = GopeedProcessHost.syncInstalledState()
    fun logFile(): File = GopeedProcessHost.logFile()
    fun exeFile(): File = GopeedProcessHost.exeFile()
}

/**
 * FFmpeg 后处理器（DASH 合轨 / 仅音频抽轨 / Live Photo remux）。
 * 使用 AI-2 已安装的私有/系统 ffmpeg（[FfplayManager.locateFfmpeg]），不自行下载。
 */
class FfmpegMuxer : DownloadPostProcessor {
    private suspend fun run(args: List<String>): Boolean = withContext(Dispatchers.IO) {
        val exe = FfplayManager.locateFfmpeg() ?: return@withContext false
        runCatching {
            val pb = ProcessBuilder(listOf(exe.absolutePath, "-hide_banner", "-loglevel", "error", "-y") + args)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor() == 0
        }.getOrDefault(false)
    }

    override suspend fun muxDash(video: File, audio: File, out: File): Boolean {
        out.parentFile?.mkdirs()
        return run(listOf("-i", video.absolutePath, "-i", audio.absolutePath, "-c", "copy",
            "-map", "0:v:0?", "-map", "1:a:0?", "-movflags", "+faststart", out.absolutePath)) && out.isFile && out.length() > 0
    }

    override suspend fun extractAudio(input: File, out: File): Boolean {
        out.parentFile?.mkdirs()
        return run(listOf("-i", input.absolutePath, "-vn", "-c:a", "copy", "-movflags", "+faststart", out.absolutePath)) &&
            out.isFile && out.length() > 0
    }

    override suspend fun remuxToMp4(input: File, out: File): Boolean {
        out.parentFile?.mkdirs()
        return run(listOf("-i", input.absolutePath, "-c", "copy", "-movflags", "+faststart", out.absolutePath)) &&
            out.isFile && out.length() > 0
    }
}

/** 桌面下载服务单例：UI 与调试页的统一入口。 */
object DesktopDownloadService {
    val gopeedEngine: GopeedEngine by lazy { GopeedEngine(DesktopGopeedHost) }

    val manager: DownloadManager by lazy {
        val s = DownloadSettings.from(DesktopDownloadSettingsStore)
        DownloadDebugLog.setEnabled(s.downloadDebugEnabled)
        DownloadManager(
            settingsProvider = { DownloadSettings.from(DesktopDownloadSettingsStore).also {
                DownloadDebugLog.setEnabled(it.downloadDebugEnabled)
            } },
            saveDirProvider = {
                SettingsBridge.getString(DownloadSettingKeys.STORAGE_DOWNLOAD_DIR)?.takeIf { it.isNotBlank() }
                    ?: File(PlatformContext.dataDir, "downloads").also { it.mkdirs() }.absolutePath
            },
            store = DesktopDownloadTaskStore(),
            chunkDownloader = ChunkDownloader(),
            hlsDownloader = HlsDownloader(),
            gopeed = gopeedEngine,
            postProcessor = FfmpegMuxer(),
            openFolderHandler = { dir -> runCatching { DesktopActions.openDirectory(dir.absolutePath) } },
        )
    }

    fun settings(): DownloadSettings = DownloadSettings.from(DesktopDownloadSettingsStore)
    fun saveSettings(s: DownloadSettings) {
        s.writeTo(DesktopDownloadSettingsStore)
        DownloadDebugLog.setEnabled(s.downloadDebugEnabled)
    }
}
