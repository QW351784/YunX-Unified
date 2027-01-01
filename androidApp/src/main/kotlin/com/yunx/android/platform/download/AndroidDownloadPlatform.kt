// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-4：Android 下载平台装配（SharedPreferences 设置、文件任务库、MediaMuxer 抽轨/合轨、前台服务持有者）。
package com.yunx.android.platform.download

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Environment
import com.yunx.core.download.ChunkDownloader
import com.yunx.core.download.DownloadDebugLog
import com.yunx.core.download.DownloadManager
import com.yunx.core.download.DownloadPostProcessor
import com.yunx.core.download.DownloadSettings
import com.yunx.core.download.DownloadTask
import com.yunx.core.download.DownloadTaskStore
import com.yunx.core.download.HlsDownloader
import com.yunx.core.download.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer

/** SharedPreferences 适配 core [KeyValueStore]。 */
class AndroidDownloadSettingsStore(context: Context) : KeyValueStore {
    private val prefs = context.applicationContext.getSharedPreferences("yunx_download_settings", Context.MODE_PRIVATE)
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

/** Android 文件任务库：一行一任务（URL 编码），不落盘 headers。 */
class AndroidDownloadTaskStore(
    private val file: File,
) : DownloadTaskStore {
    private val lock = Any()

    override fun loadAll(): List<DownloadTask> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        runCatching { file.readLines().mapNotNull { parse(it) } }.getOrDefault(emptyList())
    }

    override fun save(task: DownloadTask) = synchronized(lock) {
        write(loadAll().filter { it.id != task.id } + task)
    }

    override fun delete(taskId: Long) = synchronized(lock) { write(loadAll().filter { it.id != taskId }) }
    override fun clearFinished() = synchronized(lock) { write(loadAll().filter { !it.isFinished }) }

    private fun write(list: List<DownloadTask>) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(list.joinToString("\n") { line(it) })
        }
    }

    private fun line(t: DownloadTask): String = listOf(
        t.id.toString(), e(t.url), e(t.fileName), e(t.saveDir), e(t.platform), e(t.sourceKind),
        t.status.toString(), t.totalSize.toString(), t.downloadedSize.toString(), e(t.kind), e(t.engine),
        e(t.savePath), t.createdAt.toString(), t.updatedAt.toString(), t.chunkCount.toString(),
        t.doneChunks.toString(), e(t.errorMsg.take(256)),
    ).joinToString("\t")

    private fun parse(s: String): DownloadTask? {
        if (s.isBlank()) return null
        val p = s.split("\t")
        if (p.size < 17) return null
        return DownloadTask(
            id = p[0].toLongOrNull() ?: return null, url = d(p[1]), fileName = d(p[2]), saveDir = d(p[3]),
            platform = d(p[4]), sourceKind = d(p[5]), status = p[6].toIntOrNull() ?: 0,
            totalSize = p[7].toLongOrNull() ?: -1L, downloadedSize = p[8].toLongOrNull() ?: -1L,
            kind = d(p[9]), engine = d(p[10]), savePath = d(p[11]), createdAt = p[12].toLongOrNull() ?: 0L,
            updatedAt = p[13].toLongOrNull() ?: 0L, chunkCount = p[14].toIntOrNull() ?: 0,
            doneChunks = p[15].toIntOrNull() ?: 0, errorMsg = d(p[16]),
        )
    }

    private fun e(v: String) = URLEncoder.encode(v, "UTF-8")
    private fun d(v: String) = runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
}

/**
 * Android 后处理器（MediaExtractor + MediaMuxer，不依赖 Media3 / FFmpeg）：
 * - [muxDash]：视频文件取首条视频轨 + 音频文件取首条音频轨，copy 封装为 MP4；
 * - [extractAudio]：只抽首条音频轨写 `.m4a`；
 * - [remuxToMp4]：视频 + 音频原样 remux。
 */
class AndroidMediaMuxerPostProcessor : DownloadPostProcessor {

    override suspend fun muxDash(video: File, audio: File, out: File): Boolean = withContext(Dispatchers.IO) {
        copyToMp4(listOf(Triple(video, true, false), Triple(audio, false, true)), out)
    }

    override suspend fun extractAudio(input: File, out: File): Boolean = withContext(Dispatchers.IO) {
        copyToMp4(listOf(Triple(input, false, true)), out)
    }

    override suspend fun remuxToMp4(input: File, out: File): Boolean = withContext(Dispatchers.IO) {
        copyToMp4(listOf(Triple(input, true, true)), out)
    }

    /** [specs]：(文件, 是否要视频, 是否要音频)。成功返回 true 且产物非空。 */
    private fun copyToMp4(specs: List<Triple<File, Boolean, Boolean>>, out: File): Boolean {
        return runCatching {
            val extractors = ArrayList<MediaExtractor>()
            var muxer: MediaMuxer? = null
            var muxerStarted = false
            try {
                out.parentFile?.mkdirs()
                if (out.exists()) out.delete()
                data class Track(val extractor: MediaExtractor, val index: Int, val format: MediaFormat)
                val tracks = ArrayList<Track>()
                for (spec in specs) {
                    val file = spec.first
                    if (!file.isFile) return false
                    val wanted = buildList {
                        if (spec.second) add("video/")
                        if (spec.third) add("audio/")
                    }
                    for (prefix in wanted) {
                        val ex = MediaExtractor()
                        ex.setDataSource(file.absolutePath)
                        extractors += ex
                        var chosen = -1
                        for (i in 0 until ex.trackCount) {
                            val fmt = ex.getTrackFormat(i)
                            if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith(prefix)) { chosen = i; break }
                        }
                        if (chosen < 0) continue
                        ex.selectTrack(chosen)
                        tracks += Track(ex, chosen, ex.getTrackFormat(chosen))
                    }
                }
                if (tracks.isEmpty()) return false
                muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                tracks.forEach { t -> muxer.addTrack(t.format) }
                muxer.start()
                muxerStarted = true
                val buf = ByteBuffer.allocate(1024 * 1024)
                val info = MediaCodec.BufferInfo()
                tracks.forEachIndexed { outTrack, t ->
                    val ex = t.extractor
                    while (true) {
                        buf.clear()
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0) break
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = ex.sampleTime
                        info.flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        muxer.writeSampleData(outTrack, buf, info)
                        ex.advance()
                    }
                }
                true
            } finally {
                if (muxer != null) {
                    runCatching { if (muxerStarted) muxer.stop() }
                    runCatching { muxer.release() }
                }
                extractors.forEach { runCatching { it.release() } }
                if (out.isFile && out.length() == 0L) out.delete()
            }
        }.getOrDefault(false) && out.isFile && out.length() > 0
    }
}

/** Android 下载服务持有者（由 DownloadService 持有进程内单例；UI 直接访问）。 */
object AndroidDownloadManagerHolder {
    @Volatile
    private var manager: DownloadManager? = null

    @Synchronized
    fun init(context: Context): DownloadManager {
        manager?.let { return it }
        val app = context.applicationContext
        val store = AndroidDownloadSettingsStore(app)
        val settings = DownloadSettings.from(store)
        DownloadDebugLog.setEnabled(settings.downloadDebugEnabled)
        val defaultDir = File(
            app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(app.filesDir, "downloads"),
            ""
        ).also { it.mkdirs() }.absolutePath
        return DownloadManager(
            settingsProvider = { DownloadSettings.from(store).also { DownloadDebugLog.setEnabled(it.downloadDebugEnabled) } },
            saveDirProvider = { settings.downloadDir.takeIf { it.isNotBlank() } ?: defaultDir },
            store = AndroidDownloadTaskStore(File(app.filesDir, "download_tasks.tsv")),
            chunkDownloader = ChunkDownloader(),
            hlsDownloader = HlsDownloader(),
            postProcessor = AndroidMediaMuxerPostProcessor(),
        ).also { manager = it }
    }

    fun get(context: Context): DownloadManager = init(context)
    fun peek(): DownloadManager? = manager
}
