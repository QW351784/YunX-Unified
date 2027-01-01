// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 来源：references/YunX-Desktop data/gopeed/GopeedEngine.kt（04bdd5c）——AI-2 进程宿主拆分版。
// 分工边界（任务卡 AI-2 第 8 条 / AI-4 第 3 条）：
//   - 本文件（AI-2）：exe 子进程生命周期 —— 启动/停止/重启、端口分配、就绪探测、
//     残留进程清理、退出钩子、pid/日志文件；
//   - AI-4（core/gopeed）：REST 客户端（任务 CRUD/暂停继续/配置同步/真实连接数）与
//     内核供给（官方下载 + sha256 / 本地导入 / 更新 / 卸载）。
//   AI-4 导入/卸载内核前必须先调 [stop]（Windows 上运行中的 exe 无法覆盖/删除），
//   完成后调 [syncInstalledState] 刷新状态；REST 客户端用 [port] 连接 127.0.0.1。
package com.yunx.desktop.platform.proc

import com.yunx.desktop.platform.PlatformContext
import com.yunx.desktop.platform.log.PlatformLog as Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Gopeed 引擎 exe 子进程宿主（Windows）。
 *
 * 把 `gopeed-web-<ver>-windows-amd64.zip` 里的 `gopeed.exe` 作为**子进程**拉起，
 * 引擎自带本地 HTTP API（127.0.0.1:<随机空闲端口>），AI-4 的 REST 客户端连它。
 * 引擎数据（bolt 库）在 `<dataDir>/gopeed/storage`，日志重定向到 `<dataDir>/gopeed/gopeed.log`。
 */
object GopeedProcessHost {

    enum class State { NOT_INSTALLED, INSTALLED, RUNNING }

    private const val TAG = "GopeedHost"
    private const val DIR_NAME = "gopeed"
    private const val EXE_NAME = "gopeed.exe"
    private const val BIN_DIR_NAME = "bin"

    /** 启动后等待 HTTP API 就绪的上限（毫秒）；冷启动解压/建库一般 1-3 秒 */
    private const val READY_TIMEOUT_MS = 20_000L

    /** 停止时等待进程自行退出的上限（毫秒），超时强杀 */
    private const val STOP_TIMEOUT_MS = 3_000L

    private val _state = MutableStateFlow(State.NOT_INSTALLED)
    val state: StateFlow<State> = _state.asStateFlow()

    /** 最近一次失败原因（子进程原文），供引擎页原样展示便于排查 */
    @Volatile
    var lastError: String? = null
        private set

    /** 引擎 HTTP API 端口；未运行时为 0 */
    @Volatile
    var port: Int = 0
        private set

    @Volatile
    private var process: Process? = null

    private var shutdownHook: Thread? = null

    // ---------- 内核文件位置（字节本身由 AI-4 内核供给器管理） ----------

    /** 引擎数据根目录 `<dataDir>/gopeed` */
    fun engineDir(): File = File(PlatformContext.dataDir, DIR_NAME)

    /** 内核可执行文件 */
    fun exeFile(): File = File(File(engineDir(), BIN_DIR_NAME), EXE_NAME)

    /** 引擎存储目录（bolt 数据库） */
    fun storageDir(): File = File(engineDir(), "storage")

    /** 引擎日志文件（子进程 stdout/stderr 重定向到这里） */
    fun logFile(): File = File(engineDir(), "gopeed.log")

    private fun pidFile(): File = File(engineDir(), "engine.pid")

    fun isInstalled(): Boolean = exeFile().isFile

    /** 内核体积（引擎页展示用） */
    fun kernelSize(): Long = exeFile().takeIf { it.isFile }?.length() ?: 0L

    /**
     * 同步「是否已导入内核」这一事实到 [state]（只做一次 stat）。
     * 运行中不动；未运行时按 exe 是否存在写回 INSTALLED / NOT_INSTALLED。
     */
    fun syncInstalledState() {
        if (_state.value == State.RUNNING) return
        _state.value = if (isInstalled()) State.INSTALLED else State.NOT_INSTALLED
    }

    // ---------- 进程生命周期 ----------

    /**
     * 启动引擎（幂等：已在运行直接返回端口）。
     * @param downloadDir 引擎默认下载目录（实际落盘位置由每个任务的 `opts.path` 决定）
     * @return HTTP API 端口
     */
    fun start(downloadDir: File): Int {
        if (_state.value == State.RUNNING) return port
        val exe = exeFile()
        if (!exe.isFile) throw IllegalStateException("还没有导入 Gopeed 内核（缺少 ${exe.absolutePath}）")
        lastError = null
        // 上一次应用被强杀可能留下孤儿进程：它仍占着 bolt 存储锁，必须先清掉
        killStaleProcess()
        runCatching { downloadDir.mkdirs() }
        val localPort = pickFreePort()
        val args = buildArgs(exe, localPort, storageDir())
        return try {
            val log = logFile().also { it.parentFile?.mkdirs() }
            val pb = ProcessBuilder(args)
                .directory(engineDir())
                // stdout/stderr 落地到文件：既不阻塞子进程，也留一份可排查的运行日志
                .redirectOutput(ProcessBuilder.Redirect.appendTo(log))
                .redirectError(ProcessBuilder.Redirect.appendTo(log))
            val p = pb.start()
            process = p
            port = localPort
            registerShutdownHook()
            if (!awaitReady(localPort)) {
                // 进程还活着 ⇒ 真的没在限时内响应；已经退出 ⇒ 多半是启动参数/内核不匹配，
                // 此时把日志路径一并给出，避免统一报成「启动超时」误导排查方向。
                val exitCode = runCatching { p.exitValue() }.getOrNull()
                runCatching { p.destroyForcibly() }
                process = null
                port = 0
                val detail = if (exitCode != null) {
                    "引擎进程已退出（退出码 $exitCode），未能提供 HTTP 服务；" +
                        "详见子进程日志 ${log.absolutePath}"
                } else {
                    "启动超时（${READY_TIMEOUT_MS / 1000}s 内未响应 /api/v1/info），详见 ${log.absolutePath}"
                }
                lastError = detail
                throw IllegalStateException(detail)
            }
            runCatching { pidFile().writeText(p.pid().toString()) }
            _state.value = State.RUNNING
            Log.i(TAG, "引擎已启动：pid=${p.pid()} port=$port")
            port
        } catch (e: Exception) {
            lastError = e.message
            Log.e(TAG, "引擎启动失败：${e.message}", e)
            throw e
        }
    }

    /** 停止引擎（幂等）：先正常结束，超时强杀 */
    fun stop() {
        val p = process
        process = null
        pidFile().takeIf { it.isFile }?.delete()
        port = 0
        if (p != null) {
            runCatching {
                p.destroy()
                if (!p.waitFor(STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    Log.w(TAG, "引擎未在 ${STOP_TIMEOUT_MS}ms 内退出，强制结束")
                    p.destroyForcibly()
                    p.waitFor(2, TimeUnit.SECONDS)
                }
            }.onFailure { Log.w(TAG, "停止引擎异常：${it.message}") }
        }
        if (_state.value == State.RUNNING) _state.value = if (isInstalled()) State.INSTALLED else State.NOT_INSTALLED
        Log.i(TAG, "引擎已停止")
    }

    /** 重启（引擎页「重启引擎」）：先停再起 */
    fun restart(downloadDir: File): Int {
        stop()
        return start(downloadDir)
    }

    /** 启动参数（internal 供单测校验：仅回环监听 + 随机端口 + 独立存储目录） */
    internal fun buildArgs(exe: File, port: Int, storage: File): List<String> = listOf(
        exe.absolutePath,
        "-A", "127.0.0.1",
        "-P", port.toString(),
        "-d", storage.absolutePath
    )

    /**
     * 清掉上一次应用被强杀后残留的引擎进程（按 pid 文件精确匹配，不误伤用户自己装的 Gopeed）。
     * 匹配条件：pid 存活 且 该进程可执行文件路径就是本应用的内核 exe。
     */
    private fun killStaleProcess() {
        val pid = pidFile().takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: return
        pidFile().delete()
        if (process?.pid() == pid) return
        val handle = ProcessHandle.of(pid).orElse(null) ?: return
        if (!handle.isAlive) return
        val cmd = runCatching { handle.info().command().orElse("") }.getOrDefault("")
        if (!cmd.equals(exeFile().absolutePath, ignoreCase = true)) {
            Log.w(TAG, "pid $pid 存活但不是本应用的内核（$cmd），跳过清理")
            return
        }
        Log.w(TAG, "清理残留引擎进程 pid=$pid")
        runCatching { handle.destroyForcibly() }
    }

    private fun registerShutdownHook() {
        if (shutdownHook != null) return
        val hook = Thread { runCatching { stop() } }
        shutdownHook = hook
        runCatching { Runtime.getRuntime().addShutdownHook(hook) }
    }

    /** 取一个本机空闲端口（先探测再释放；与引擎实际绑定之间存在极小竞态，失败会重启重试） */
    private fun pickFreePort(): Int = ServerSocket(0).use { it.localPort }

    /**
     * 轮询 `/api/v1/info` 直到引擎就绪。
     * 只用 JDK HttpURLConnection + 显式 NO_PROXY：localhost 请求绝不能走应用代理。
     * （任务级 REST 交互由 AI-4 客户端负责，这里只做存活探测。）
     */
    private fun awaitReady(port: Int): Boolean {
        val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
        val url = URL("http://127.0.0.1:$port/api/v1/info")
        while (System.currentTimeMillis() < deadline) {
            process?.let { if (!it.isAlive) return false }
            val ok = runCatching {
                val conn = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
                conn.connectTimeout = 1000
                conn.readTimeout = 2000
                try {
                    conn.responseCode in 200..299
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(false)
            if (ok) return true
            Thread.sleep(200L)
        }
        return false
    }
}
