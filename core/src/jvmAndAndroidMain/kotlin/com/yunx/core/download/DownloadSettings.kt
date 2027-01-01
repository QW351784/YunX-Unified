/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

/**
 * 下载相关的设置键名（与 `docs/公共接口契约与工程结构.md` 及 AI-5 `Settings.kt` schema 一致）。
 * 第 4 项只读写这些键，不直接持有设置存储实现。
 */
object DownloadSettingKeys {
    // 下载
    const val ENGINE = "downloadEngine"
    const val THREADS = "downloadThreads"
    const val PLATFORM_THREADS = "platformDownloadThreads"
    const val MAX_CONCURRENT = "maxConcurrentDownloads"
    const val SPEED_LIMIT_KBPS = "speedLimitKbps"
    const val DOWNLOAD_DIR = "downloadDir"
    const val GOPEED_MAX_RUNNING = "gopeedMaxRunning"
    const val MULTI_ACCOUNT_ENABLED = "multiAccountDownloadEnabled"
    const val MULTI_SOURCE_ENABLED = "multiSourceDownloadEnabled"
    const val HTTP2_ENABLED = "http2Enabled"
    const val READ_BUFFER_KB = "readBufferKb"
    const val SLOW_PREEMPT_ENABLED = "slowPreemptEnabled"
    const val SLOW_THRESHOLD_KBPS = "slowThresholdKbps"
    const val SLOW_DURATION_SEC = "slowDurationSec"
    const val SINGLE_THREAD_DIRECT_WRITE = "singleThreadDirectWrite"
    const val MULTI_THREAD_DIRECT_WRITE = "multiThreadDirectWrite"
    const val HOME_SHORTCUTS_ENABLED = "homeShortcutsEnabled"
    const val DETAILED_FILE_NAMING = "detailedFileNaming"
    const val BATCH_DOWNLOAD_NEW_FOLDER = "batchDownloadNewFolder"
    const val FULL_SHA256_ENABLED = "fullSha256Enabled"
    const val DOWNLOAD_DEBUG_ENABLED = "downloadDebugEnabled"

    // 网络 / 存储（读取代理与目录）
    const val PROXY_MODE = "proxyMode"
    const val PROXY_HOST = "proxyHost"
    const val PROXY_PORT = "proxyPort"
    const val STORAGE_DOWNLOAD_DIR = "storageDownloadDir"
    const val OPEN_FOLDER_AFTER_DOWNLOAD = "openFolderAfterDownload"

    // 杂项（不属设置 schema 的引擎运行态/缓存键）
    const val GOPEED_AUTO_START = "gopeedAutoStart"
    const val TRACKERS_LIST = "p2pTrackers"
    const val DHT_ENABLED = "p2pDhtEnabled"
    const val BAIDU_P2P_MODE = "baiduP2pMode"
    const val BAIDU_P2P_SNAPSHOT_CONFIRMED = "baiduP2pSnapshotConfirmed"
}

/** 最小键值后端接口（AI-5 SettingsStore / Desktop SettingsBridge / Android SharedPreferences 适配）。 */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

/** 内存键值后端（单测 / 缺省兜底）。 */
class MemoryKeyValueStore(
    initial: Map<String, String> = emptyMap(),
) : KeyValueStore {
    private val map = java.util.concurrent.ConcurrentHashMap(initial)
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) { map[key] = value }
    fun snapshot(): Map<String, String> = HashMap(map)
}

/**
 * 下载设置快照（不可变），校验范围与默认值：
 * - 线程 1..512；并发 1..16；限速 0..10_000_000 KB/s（0=不限）；
 * - 读缓冲 16..4096 KB（契约要求）；
 * - 慢连接阈值 1..10240 KB/s；判定时长 3..120 秒；
 * - Gopeed 并发 1..64。
 */
data class DownloadSettings(
    val engine: String = DownloadEngineKind.BUILTIN,
    val threads: Int = DEFAULT_THREADS,
    val platformThreads: Map<String, Int> = emptyMap(),
    val maxConcurrent: Int = DEFAULT_MAX_CONCURRENT,
    val speedLimitKbps: Int = 0,
    val downloadDir: String = "",
    val gopeedMaxRunning: Int = DEFAULT_GOPEED_MAX_RUNNING,
    val multiAccountEnabled: Boolean = false,
    val multiSourceEnabled: Boolean = false,
    val http2Enabled: Boolean = true,
    val readBufferKb: Int = DEFAULT_READ_BUFFER_KB,
    val slowPreemptEnabled: Boolean = true,
    val slowThresholdKbps: Int = DEFAULT_SLOW_THRESHOLD_KBPS,
    val slowDurationSec: Int = DEFAULT_SLOW_DURATION_SEC,
    val singleThreadDirectWrite: Boolean = false,
    val multiThreadDirectWrite: Boolean = true,
    val homeShortcutsEnabled: Boolean = true,
    val detailedFileNaming: Boolean = false,
    val batchDownloadNewFolder: Boolean = true,
    val fullSha256Enabled: Boolean = false,
    val downloadDebugEnabled: Boolean = false,
    val openFolderAfterDownload: Boolean = false,
    val proxyMode: String = "direct",
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val trackers: List<String> = DEFAULT_TRACKERS,
    val dhtEnabled: Boolean = true,
    val gopeedAutoStart: Boolean = true,
    val baiduP2pMode: String = BAIDU_MODE_CDN_PREFER,
    val baiduP2pSnapshotConfirmed: Boolean = false,
    val gopeedConnections: Int = DEFAULT_GOPEED_CONNECTIONS,
) {

    fun threadsFor(platform: String): Int {
        val key = platform.trim().lowercase()
        val per = platformThreads.entries.firstOrNull { it.key.trim().lowercase() == key }?.value
        return (per ?: threads).coerceIn(MIN_THREADS, MAX_THREADS)
    }

    fun runtimeConfig(): DownloadRuntimeConfig = DownloadRuntimeConfig(
        threads = threadsFor(""),
        maxConcurrent = maxConcurrent,
        speedLimitBps = speedLimitKbps.toLong() * 1024L,
        readBufferBytes = readBufferKb * 1024,
        http2Enabled = http2Enabled,
        singleThreadDirectWrite = singleThreadDirectWrite,
        multiThreadDirectWrite = multiThreadDirectWrite,
        slowPreemptEnabled = slowPreemptEnabled,
        slowThresholdBps = slowThresholdKbps.toLong() * 1024L,
        slowDurationMs = slowDurationSec.toLong() * 1000L,
        fullSha256Enabled = fullSha256Enabled,
        gopeedMaxRunning = gopeedMaxRunning,
        gopeedConnections = gopeedConnections,
        proxyHost = if (proxyMode == "manual") proxyHost.takeIf { it.isNotBlank() } else null,
        proxyPort = if (proxyMode == "manual") proxyPort else 0,
    )

    /** 写回 [store]（全部使用契约键名；集合同步为 `platform=a:b;...` 形式）。 */
    fun writeTo(store: KeyValueStore) {
        store.putString(DownloadSettingKeys.ENGINE, engine)
        store.putString(DownloadSettingKeys.THREADS, threads.coerceIn(MIN_THREADS, MAX_THREADS).toString())
        store.putString(DownloadSettingKeys.PLATFORM_THREADS, encodePlatformThreads(platformThreads))
        store.putString(DownloadSettingKeys.MAX_CONCURRENT, maxConcurrent.coerceIn(1, MAX_CONCURRENT_LIMIT).toString())
        store.putString(DownloadSettingKeys.SPEED_LIMIT_KBPS, speedLimitKbps.coerceIn(0, MAX_SPEED_KBPS).toString())
        store.putString(DownloadSettingKeys.DOWNLOAD_DIR, downloadDir)
        store.putString(DownloadSettingKeys.GOPEED_MAX_RUNNING, gopeedMaxRunning.coerceIn(1, 64).toString())
        store.putString(DownloadSettingKeys.MULTI_ACCOUNT_ENABLED, multiAccountEnabled.toString())
        store.putString(DownloadSettingKeys.MULTI_SOURCE_ENABLED, multiSourceEnabled.toString())
        store.putString(DownloadSettingKeys.HTTP2_ENABLED, http2Enabled.toString())
        store.putString(DownloadSettingKeys.READ_BUFFER_KB, readBufferKb.coerceIn(MIN_READ_BUFFER_KB, MAX_READ_BUFFER_KB).toString())
        store.putString(DownloadSettingKeys.SLOW_PREEMPT_ENABLED, slowPreemptEnabled.toString())
        store.putString(DownloadSettingKeys.SLOW_THRESHOLD_KBPS, slowThresholdKbps.coerceIn(1, 10240).toString())
        store.putString(DownloadSettingKeys.SLOW_DURATION_SEC, slowDurationSec.coerceIn(3, 120).toString())
        store.putString(DownloadSettingKeys.SINGLE_THREAD_DIRECT_WRITE, singleThreadDirectWrite.toString())
        store.putString(DownloadSettingKeys.MULTI_THREAD_DIRECT_WRITE, multiThreadDirectWrite.toString())
        store.putString(DownloadSettingKeys.HOME_SHORTCUTS_ENABLED, homeShortcutsEnabled.toString())
        store.putString(DownloadSettingKeys.DETAILED_FILE_NAMING, detailedFileNaming.toString())
        store.putString(DownloadSettingKeys.BATCH_DOWNLOAD_NEW_FOLDER, batchDownloadNewFolder.toString())
        store.putString(DownloadSettingKeys.FULL_SHA256_ENABLED, fullSha256Enabled.toString())
        store.putString(DownloadSettingKeys.DOWNLOAD_DEBUG_ENABLED, downloadDebugEnabled.toString())
        store.putString(DownloadSettingKeys.OPEN_FOLDER_AFTER_DOWNLOAD, openFolderAfterDownload.toString())
        store.putString(DownloadSettingKeys.PROXY_MODE, proxyMode)
        store.putString(DownloadSettingKeys.PROXY_HOST, proxyHost)
        store.putString(DownloadSettingKeys.PROXY_PORT, proxyPort.toString())
        store.putString(DownloadSettingKeys.TRACKERS_LIST, trackers.joinToString("\n"))
        store.putString(DownloadSettingKeys.DHT_ENABLED, dhtEnabled.toString())
        store.putString(DownloadSettingKeys.GOPEED_AUTO_START, gopeedAutoStart.toString())
        store.putString(DownloadSettingKeys.BAIDU_P2P_MODE, baiduP2pMode)
        store.putString(DownloadSettingKeys.BAIDU_P2P_SNAPSHOT_CONFIRMED, baiduP2pSnapshotConfirmed.toString())
    }

    companion object {
        const val MIN_THREADS = 1
        const val MAX_THREADS = 512
        const val DEFAULT_THREADS = 32
        const val MAX_CONCURRENT_LIMIT = 16
        const val DEFAULT_MAX_CONCURRENT = 3
        const val MIN_READ_BUFFER_KB = 16
        const val MAX_READ_BUFFER_KB = 4096
        const val DEFAULT_READ_BUFFER_KB = 64
        const val MAX_SPEED_KBPS = 10_000_000
        const val DEFAULT_SLOW_THRESHOLD_KBPS = 12
        const val DEFAULT_SLOW_DURATION_SEC = 15
        const val DEFAULT_GOPEED_MAX_RUNNING = 5
        const val DEFAULT_GOPEED_CONNECTIONS = 16
        const val BAIDU_MODE_CDN_PREFER = "cdnPreferred"
        const val BAIDU_MODE_P2P_FIRST = "p2pFirst"
        const val PROXY_DIRECT = "direct"
        const val PROXY_SYSTEM = "system"
        const val PROXY_MANUAL = "manual"

        /** 默认 Tracker 列表（公共 BT Tracker；用户可在 Tracker 页增删/重置）。 */
        val DEFAULT_TRACKERS: List<String> = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://exodus.desync.com:6969/announce",
            "udp://tracker.openbittorrent.com:6969/announce",
            "https://tracker.gbitt.info:443/announce",
            "udp://tracker.tiny-vps.com:6969/announce",
            "udp://open.demonii.com:1337/announce",
        )

        fun encodePlatformThreads(map: Map<String, Int>): String =
            map.entries.filter { it.key.isNotBlank() && it.value > 0 }
                .joinToString(";") { "${it.key.trim()}=${it.value.coerceIn(MIN_THREADS, MAX_THREADS)}" }

        fun decodePlatformThreads(raw: String?): Map<String, Int> {
            if (raw.isNullOrBlank()) return emptyMap()
            return raw.split(';', ',', '\n')
                .mapNotNull { part ->
                    val kv = part.split('=', limit = 2)
                    if (kv.size != 2) return@mapNotNull null
                    val v = kv[1].trim().toIntOrNull() ?: return@mapNotNull null
                    val k = kv[0].trim()
                    if (k.isEmpty()) null else k to v.coerceIn(MIN_THREADS, MAX_THREADS)
                }
                .toMap()
        }

        fun from(store: KeyValueStore): DownloadSettings = DownloadSettings(
            engine = store.getString(DownloadSettingKeys.ENGINE)?.takeIf { it in ALLOWED_ENGINES } ?: DownloadEngineKind.BUILTIN,
            threads = store.getString(DownloadSettingKeys.THREADS)?.toIntOrNull()?.coerceIn(MIN_THREADS, MAX_THREADS) ?: DEFAULT_THREADS,
            platformThreads = decodePlatformThreads(store.getString(DownloadSettingKeys.PLATFORM_THREADS)),
            maxConcurrent = store.getString(DownloadSettingKeys.MAX_CONCURRENT)?.toIntOrNull()?.coerceIn(1, MAX_CONCURRENT_LIMIT) ?: DEFAULT_MAX_CONCURRENT,
            speedLimitKbps = store.getString(DownloadSettingKeys.SPEED_LIMIT_KBPS)?.toIntOrNull()?.coerceIn(0, MAX_SPEED_KBPS) ?: 0,
            downloadDir = store.getString(DownloadSettingKeys.DOWNLOAD_DIR).orEmpty(),
            gopeedMaxRunning = store.getString(DownloadSettingKeys.GOPEED_MAX_RUNNING)?.toIntOrNull()?.coerceIn(1, 64) ?: DEFAULT_GOPEED_MAX_RUNNING,
            multiAccountEnabled = store.getString(DownloadSettingKeys.MULTI_ACCOUNT_ENABLED)?.toBooleanStrictOrNull() ?: false,
            multiSourceEnabled = store.getString(DownloadSettingKeys.MULTI_SOURCE_ENABLED)?.toBooleanStrictOrNull() ?: false,
            http2Enabled = store.getString(DownloadSettingKeys.HTTP2_ENABLED)?.toBooleanStrictOrNull() ?: true,
            readBufferKb = store.getString(DownloadSettingKeys.READ_BUFFER_KB)?.toIntOrNull()?.coerceIn(MIN_READ_BUFFER_KB, MAX_READ_BUFFER_KB) ?: DEFAULT_READ_BUFFER_KB,
            slowPreemptEnabled = store.getString(DownloadSettingKeys.SLOW_PREEMPT_ENABLED)?.toBooleanStrictOrNull() ?: true,
            slowThresholdKbps = store.getString(DownloadSettingKeys.SLOW_THRESHOLD_KBPS)?.toIntOrNull()?.coerceIn(1, 10240) ?: DEFAULT_SLOW_THRESHOLD_KBPS,
            slowDurationSec = store.getString(DownloadSettingKeys.SLOW_DURATION_SEC)?.toIntOrNull()?.coerceIn(3, 120) ?: DEFAULT_SLOW_DURATION_SEC,
            singleThreadDirectWrite = store.getString(DownloadSettingKeys.SINGLE_THREAD_DIRECT_WRITE)?.toBooleanStrictOrNull() ?: false,
            multiThreadDirectWrite = store.getString(DownloadSettingKeys.MULTI_THREAD_DIRECT_WRITE)?.toBooleanStrictOrNull() ?: true,
            homeShortcutsEnabled = store.getString(DownloadSettingKeys.HOME_SHORTCUTS_ENABLED)?.toBooleanStrictOrNull() ?: true,
            detailedFileNaming = store.getString(DownloadSettingKeys.DETAILED_FILE_NAMING)?.toBooleanStrictOrNull() ?: false,
            batchDownloadNewFolder = store.getString(DownloadSettingKeys.BATCH_DOWNLOAD_NEW_FOLDER)?.toBooleanStrictOrNull() ?: true,
            fullSha256Enabled = store.getString(DownloadSettingKeys.FULL_SHA256_ENABLED)?.toBooleanStrictOrNull() ?: false,
            downloadDebugEnabled = store.getString(DownloadSettingKeys.DOWNLOAD_DEBUG_ENABLED)?.toBooleanStrictOrNull() ?: false,
            openFolderAfterDownload = store.getString(DownloadSettingKeys.OPEN_FOLDER_AFTER_DOWNLOAD)?.toBooleanStrictOrNull() ?: false,
            proxyMode = store.getString(DownloadSettingKeys.PROXY_MODE)?.takeIf { it in ALLOWED_PROXY_MODES } ?: PROXY_DIRECT,
            proxyHost = store.getString(DownloadSettingKeys.PROXY_HOST).orEmpty(),
            proxyPort = store.getString(DownloadSettingKeys.PROXY_PORT)?.toIntOrNull()?.coerceIn(0, 65535) ?: 0,
            trackers = store.getString(DownloadSettingKeys.TRACKERS_LIST)
                ?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: DEFAULT_TRACKERS,
            dhtEnabled = store.getString(DownloadSettingKeys.DHT_ENABLED)?.toBooleanStrictOrNull() ?: true,
            gopeedAutoStart = store.getString(DownloadSettingKeys.GOPEED_AUTO_START)?.toBooleanStrictOrNull() ?: true,
            baiduP2pMode = store.getString(DownloadSettingKeys.BAIDU_P2P_MODE)?.takeIf { it in ALLOWED_BAIDU_MODES } ?: BAIDU_MODE_CDN_PREFER,
            baiduP2pSnapshotConfirmed = store.getString(DownloadSettingKeys.BAIDU_P2P_SNAPSHOT_CONFIRMED)?.toBooleanStrictOrNull() ?: false,
        )

        val ALLOWED_ENGINES = setOf(DownloadEngineKind.BUILTIN, DownloadEngineKind.GOPEED, DownloadEngineKind.BAIDU_P2P)
        val ALLOWED_PROXY_MODES = setOf(PROXY_DIRECT, PROXY_SYSTEM, PROXY_MANUAL)
        val ALLOWED_BAIDU_MODES = setOf(BAIDU_MODE_CDN_PREFER, BAIDU_MODE_P2P_FIRST)
    }
}
