/*
 * YunX (云析) - Unified shared core, gopeed stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.gopeed

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Gopeed 内核供给器（Windows exe）：
 * 官方 Release（`GopeedLab/gopeed`）的 `gopeed-web-<tag>-windows-<arch>.zip` 下载 → sha256 校验 →
 * 解包出 `gopeed.exe` 到 `<engineDir>/bin/`；支持本地 zip/exe 导入、更新（覆盖安装）、卸载。
 *
 * 约定：导入/更新/卸载前由调用方先停掉子进程（[GopeedEngine.stop] / AI-2 宿主 `stop`）。
 * 进程宿主生命周期由 Windows `windowsApp/platform/proc/GopeedProcessHost`（AI-2）负责，
 * 本类只管内核文件本身。
 */
object GopeedKernelProvisioner {
    const val RELEASES_LATEST_URL = "https://api.github.com/repos/GopeedLab/gopeed/releases/latest"
    const val ASSET_PREFIX = "gopeed-web-"
    const val EXE_NAME = "gopeed.exe"
    const val BIN_DIR = "bin"
    private const val MAX_KERNEL_BYTES = 512L * 1024 * 1024

    data class Plan(
        val version: String,
        val assetName: String,
        val url: String,
        val fallbackUrl: String,
        val size: Long,
        val digest: String,
    )

    enum class Stage { RESOLVING, DOWNLOADING, VERIFYING, INSTALLING, DONE }

    data class Progress(val stage: Stage, val downloaded: Long = 0, val total: Long = -1, val message: String = "")

    fun archSuffix(osArch: String = System.getProperty("os.arch").orEmpty()): String {
        val arch = osArch.lowercase()
        return if (arch.contains("aarch64") || arch.contains("arm64")) "arm64" else "amd64"
    }

    fun assetNameFor(tag: String, osArch: String = System.getProperty("os.arch").orEmpty()): String =
        "${ASSET_PREFIX}${tag}-windows-${archSuffix(osArch)}.zip"

    fun exeFile(engineDir: File): File = File(File(engineDir, BIN_DIR), EXE_NAME)
    fun tempDir(engineDir: File): File = File(engineDir, "kernel")

    fun isInstalled(engineDir: File): Boolean = exeFile(engineDir).isFile

    /** 从 GitHub Release JSON 解析本机计划（纯函数，便于单测）。 */
    fun parsePlan(releaseJson: JSONObject, osArch: String = System.getProperty("os.arch").orEmpty(), mirrorPrefix: String? = null): Plan {
        val tag = releaseJson.optString("tag_name").trim()
        if (tag.isBlank()) throw IllegalStateException("官方 Release 缺少版本号")
        val wanted = assetNameFor(tag, osArch)
        val assets = releaseJson.optJSONArray("assets") ?: throw IllegalStateException("Release 没有 assets")
        var direct = ""
        var size = -1L
        var digest = ""
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            if (a.optString("name").equals(wanted, ignoreCase = true)) {
                direct = a.optString("browser_download_url")
                size = a.optLong("size", -1L)
                digest = a.optString("digest")
                break
            }
        }
        if (direct.isBlank()) throw IllegalStateException("Release（$tag）中没有 $wanted")
        val mirrored = if (!mirrorPrefix.isNullOrBlank()) mirrorUrl(direct, mirrorPrefix) else direct
        return Plan(
            version = tag,
            assetName = wanted,
            url = if (mirrored != direct) mirrored else direct,
            fallbackUrl = direct,
            size = size,
            digest = digest,
        )
    }

    /** 镜像前缀拼接：`https://mirror.example/https://github.com/...`（GitHubMirror 规则）。 */
    fun mirrorUrl(directUrl: String, prefix: String): String {
        val p = prefix.trim().trimEnd('/')
        if (p.isEmpty()) return directUrl
        return "$p/$directUrl"
    }

    /** 校验 sha256；digest 支持 `sha256:<hex>` 与裸 hex；留空表示不校验（返回 true）。 */
    fun verifySha256(file: File, digest: String): Boolean {
        val expected = digest.trim().removePrefix("sha256:").removePrefix("SHA256:").lowercase()
        if (expected.isEmpty()) return true
        if (!Regex("^[0-9a-f]{64}$").matches(expected)) return false
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1024 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        val actual = md.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return actual == expected
    }

    /**
     * 从 zip 解包 `gopeed.exe` 到 `<engineDir>/bin/gopeed.exe`（防 zip-slip：只按文件名匹配提取）。
     * @return 安装后的 exe；失败抛异常
     */
    fun installFromArchive(zipFile: File, engineDir: File): File = withContextSafe {
        val exe = exeFile(engineDir)
        exe.parentFile?.mkdirs()
        val tmp = File(exe.parentFile, "$EXE_NAME.tmp")
        var found = false
        ZipInputStream(zipFile.inputStream().buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                if (entry.isDirectory) continue
                val baseName = entry.name.replace('\\', '/').substringAfterLast('/')
                if (baseName.equals(EXE_NAME, ignoreCase = true)) {
                    FileOutputStream(tmp).use { out -> zin.copyTo(out) }
                    found = true
                    break
                }
            }
        }
        if (!found) {
            tmp.delete()
            throw IllegalStateException("内核包中没有 $EXE_NAME")
        }
        if (tmp.length() <= 0L) {
            tmp.delete()
            throw IllegalStateException("内核包中 $EXE_NAME 为空")
        }
        if (exe.exists()) exe.delete()
        if (!tmp.renameTo(exe)) {
            tmp.copyTo(exe, overwrite = true)
            tmp.delete()
        }
        exe
    }

    /** 本地导入：zip 自动解包；直接是 exe 则复制到 bin。 */
    fun importLocal(file: File, engineDir: File): File {
        require(file.isFile) { "本地文件不存在: ${file.absolutePath}" }
        if (file.name.equals(EXE_NAME, ignoreCase = true)) {
            val exe = exeFile(engineDir)
            exe.parentFile?.mkdirs()
            file.copyTo(exe, overwrite = true)
            return exe
        }
        if (!file.name.endsWith(".zip", ignoreCase = true)) {
            throw IllegalArgumentException("仅支持 Gopeed 内核 zip 包或 $EXE_NAME")
        }
        return installFromArchive(file, engineDir)
    }

    fun uninstall(engineDir: File): Boolean {
        val exe = exeFile(engineDir)
        val ok = !exe.exists() || exe.delete()
        runCatching { File(engineDir, BIN_DIR).deleteRecursively() }
        runCatching { tempDir(engineDir).deleteRecursively() }
        return ok
    }

    /**
     * 下载并安装内核：主 URL 失败自动回退直连；校验 sha256（若计划带 digest）；返回安装后的 exe。
     */
    suspend fun downloadAndInstall(
        plan: Plan,
        engineDir: File,
        client: OkHttpClient,
        onProgress: (Progress) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        val dir = tempDir(engineDir).apply { mkdirs() }
        val zip = File(dir, plan.assetName)
        val urls = listOf(plan.url, plan.fallbackUrl).filter { it.isNotBlank() }.distinct()
        var lastError: Exception? = null
        var downloaded = false
        for (url in urls) {
            try {
                onProgress(Progress(Stage.DOWNLOADING, 0, plan.size))
                val req = Request.Builder().url(url).header("User-Agent", "YunX-Unified").get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw java.io.IOException("空响应")
                    val total = body.contentLength().takeIf { it > 0 } ?: plan.size
                    if (total > MAX_KERNEL_BYTES) throw java.io.IOException("内核包超过大小上限")
                    FileOutputStream(zip).use { out ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(256 * 1024)
                            var sum = 0L
                            var lastReport = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                sum += n
                                if (sum > MAX_KERNEL_BYTES) throw java.io.IOException("内核包超过大小上限")
                                if (sum - lastReport >= 1024 * 1024) {
                                    lastReport = sum
                                    onProgress(Progress(Stage.DOWNLOADING, sum, total))
                                }
                            }
                            onProgress(Progress(Stage.DOWNLOADING, sum, total))
                        }
                    }
                }
                downloaded = true
                break
            } catch (e: Exception) {
                lastError = e
                zip.delete()
            }
        }
        if (!downloaded) throw IllegalStateException("Gopeed 内核下载失败：${lastError?.message}")
        onProgress(Progress(Stage.VERIFYING, zip.length(), zip.length()))
        if (!verifySha256(zip, plan.digest)) {
            zip.delete()
            throw IllegalStateException("Gopeed 内核 sha256 校验失败")
        }
        onProgress(Progress(Stage.INSTALLING, zip.length(), zip.length()))
        val exe = installFromArchive(zip, engineDir)
        zip.delete()
        onProgress(Progress(Stage.DONE, zip.length(), zip.length()))
        exe
    }

    private fun <T> withContextSafe(block: () -> T): T = block()
}
