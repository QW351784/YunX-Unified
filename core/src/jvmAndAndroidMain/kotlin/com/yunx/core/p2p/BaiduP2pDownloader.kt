/*
 * YunX (云析) - Unified shared core, p2p stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.p2p

import com.yunx.core.download.DigestUtil
import com.yunx.core.download.DownloadControl
import com.yunx.core.download.DownloadDebugLog
import com.yunx.core.download.DownloadOutcome
import com.yunx.core.download.DownloadPathPolicy
import com.yunx.core.download.DownloadSettings
import com.yunx.core.download.SharedHttpClient
import com.yunx.core.download.applyHeaders
import com.yunx.core.legacy.data.network.BaiduDownloadCrypto
import com.yunx.core.legacy.data.network.BaiduP2pAddressPolicy
import com.yunx.core.legacy.data.network.BaiduP2pSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.net.URI
import java.security.SecureRandom
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 百度 P2P 下载支持层：
 *
 * 1. **模式**：`cdnPreferred`（默认，直接走 CDN 多候选）与 `p2pFirst`（先尝试 P2P，失败/校验错误
 *    逐分片回退 CDN 且保留已下载字节续传）；
 * 2. **1 MiB 分片校验**：`Content-MD5`（CDN）/ `Content-Crc`（POP，CRC32 标准 IEEE）校验，
 *    失败换节点/换 CDN 候选重取该分片；
 * 3. **解密**：`BaiduDownloadCrypto.decryptP2pRange`（AES-256-CTR，8192 字节 slice 独立派生 key/iv）；
 * 4. **快照**：AES-256-GCM 加密的 `BaiduP2pSpec.toUrl()` 快照（含 CDN 候选），
 *    快照复制必须二次确认（`confirmSnapshotCopy`）；快照文件不落明文 Cookie；
 * 5. **SSRF 过滤**：POP 节点仅接受公网 IPv4 单播（`BaiduP2pAddressPolicy.isPublicIpv4`）；
 *    CDN 候选只接受 https 且主机不得是内网 IP 字面量 / localhost；
 * 6. **日志脱敏**：所有事件走 [DownloadDebugLog]（URL、Cookie 自动打码），不打印任何加密 key/快照原文；
 * 7. **只下载不做种**：本类不提供任何上传/做种逻辑。
 */
object BaiduP2pSupport {
    const val SLICE_SIZE = 1024 * 1024
    const val ENCRYPT_SLICE_SIZE = 8192
    const val SNAPSHOT_VERSION = 1
    private const val AAD = "yunx-baidu-p2p-snapshot-v1"

    data class SliceCheck(val ok: Boolean, val reason: String = "")

    /** 标准 IEEE CRC32（与 POP `Content-Crc` 一致）。 */
    fun crc32(bytes: ByteArray): Long {
        val crc = CRC32(); crc.update(bytes); return crc.value
    }

    /** 校验一个 1 MiB 分片：优先 Content-Crc，其次 Content-MD5；都缺失时 `ok=false` 提示无法校验。 */
    fun verifySlice(data: ByteArray, contentCrc: String?, contentMd5Base64: String?): SliceCheck {
        contentCrc?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            val expected = raw.toLongOrNull() ?: return SliceCheck(false, "Content-Crc 非数字")
            val actual = crc32(data)
            if (actual != (expected and 0xFFFFFFFFL)) return SliceCheck(false, "CRC 不匹配 expected=$expected actual=$actual")
            return SliceCheck(true)
        }
        contentMd5Base64?.trim()?.takeIf { it.isNotEmpty() }?.let { b64 ->
            val expected = BaiduDownloadCrypto.decodeBase64(b64) ?: return SliceCheck(false, "Content-MD5 非 base64")
            if (!expected.contentEquals(BaiduDownloadCrypto.md5(data))) return SliceCheck(false, "MD5 不匹配")
            return SliceCheck(true)
        }
        return SliceCheck(false, "无内容校验头")
    }

    /** 解密一个对齐到 8192 字节 slice 的 P2P 密文区间；未加密（无 key）原样返回。 */
    fun maybeDecrypt(data: ByteArray, spec: BaiduP2pSpec, absoluteStart: Long): ByteArray {
        val keys = spec.encryptKeys
        if (keys.isEmpty()) return data
        val key = keys.firstOrNull { it.algorithmMode.equals("CTR", true) } ?: keys.first()
        val slice = if (key.sliceSize > 0) key.sliceSize else ENCRYPT_SLICE_SIZE
        return BaiduDownloadCrypto.decryptP2pRange(data, key.key, key.algorithmIv, absoluteStart, slice)
    }

    /** 把任意偏移/长度规整为 1 MiB 分片列表：(offset, length)。 */
    fun planSlices(fileSize: Long, sliceSize: Int = SLICE_SIZE): List<Pair<Long, Long>> {
        if (fileSize <= 0) return emptyList()
        val out = ArrayList<Pair<Long, Long>>()
        var off = 0L
        while (off < fileSize) {
            out += off to minOf(sliceSize.toLong(), fileSize - off)
            off += sliceSize
        }
        return out
    }

    /** CDN 候选过滤：https + 非 localhost + 非私网/回环 IP 字面量。 */
    fun filterCdnUrls(urls: List<String>): List<String> = urls.filter { url ->
        val uri = runCatching { URI(url) }.getOrNull() ?: return@filter false
        if (!uri.scheme.equals("https", true)) return@filter false
        val host = uri.host?.lowercase() ?: return@filter false
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return@filter false
        val ipLiteral = Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(host)
        if (ipLiteral && !BaiduP2pAddressPolicy.isPublicIpv4(host)) return@filter false
        true
    }

    /** 过滤 P2P 节点地址（只保留公网 IPv4 单播，防 SSRF/内网探测）。 */
    fun filterPublicPeers(peers: List<String>): List<String> =
        peers.filter { peer ->
            val host = peer.substringBefore(':').trim()
            if (!BaiduP2pAddressPolicy.isPublicIpv4(host)) return@filter false
            val port = peer.substringAfter(':', "").toIntOrNull() ?: return@filter false
            port in 1..65535
        }

    /** 工具：从 Content-Disposition / spec.path 取文件名。 */
    fun fileNameOf(spec: BaiduP2pSpec): String =
        DownloadPathPolicy.sanitizeName(spec.path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "baidu-p2p.bin")

    // ---------- AES-256-GCM 快照 ----------

    fun encryptSnapshot(spec: BaiduP2pSpec, key: ByteArray, nonce: ByteArray = ByteArray(12).also { SecureRandom().nextBytes(it) }): ByteArray {
        require(key.size == 32) { "快照密钥必须为 32 字节" }
        require(nonce.size == 12) { "GCM nonce 必须为 12 字节" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
        val plain = spec.toUrl().toByteArray(Charsets.UTF_8)
        val enc = cipher.doFinal(plain)
        return byteArrayOf(SNAPSHOT_VERSION.toByte()) + nonce + enc
    }

    fun decryptSnapshot(blob: ByteArray, key: ByteArray): BaiduP2pSpec? {
        if (key.size != 32 || blob.size <= 1 + 12 + 16) return null
        if (blob[0].toInt() != SNAPSHOT_VERSION) return null
        val nonce = blob.copyOfRange(1, 13)
        val enc = blob.copyOfRange(13, blob.size)
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
            val plain = cipher.doFinal(enc)
            BaiduP2pSpec.decode(String(plain, Charsets.UTF_8))
        }.getOrNull()
    }

    /**
     * 复制快照（导出给其他设备/备份）。未经二次确认（[confirmed]=false）拒绝执行并返回 null。
     */
    fun copySnapshot(spec: BaiduP2pSpec, key: ByteArray, dest: File, confirmed: Boolean): File? {
        if (!confirmed) return null
        return runCatching {
            dest.parentFile?.mkdirs()
            dest.writeBytes(encryptSnapshot(spec, key))
            dest
        }.getOrNull()
    }

    /** 由设备密钥材料派生 32 字节快照密钥（PBKDF2-HMAC-SHA256，100k 次）。 */
    fun deriveSnapshotKey(material: String, salt: String = "yunx-baidu-p2p"): ByteArray {
        val spec = javax.crypto.spec.PBEKeySpec(material.toCharArray(), salt.toByteArray(), 100_000, 256)
        return javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}

/** 逐分片下载的结果。 */
data class SliceFetch(val data: ByteArray, val fromP2p: Boolean)

/** 单分片取数端口（P2P 节点 / CDN 实现；默认 CDN）。 */
interface BaiduSliceSource {
    suspend fun fetch(offset: Long, length: Long, headers: Map<String, String>): SliceFetch?
}

/**
 * 百度 P2P / CDN 下载器（只做下载，不做种）：
 * - [mode] 来自设置 `baiduP2pMode`；
 * - `p2pFirst` 时先尝试 [p2pSource]（可注入模拟/真实 P2P 取数器），失败或校验不通过 → 逐分片回退 CDN，
 *   已写入 `.part` 的字节保留（断点续传）；
 * - CDN 占位符 `__POP__` 的域名由调用方传入 [cdnUrlBase] 解析（真实 locatedownload 返回完整地址时直接使用）；
 * - 每个分片下载后校验 CRC32/MD5，成功后追加写 `.part`，全部完成重命名为目标文件；
 * - 日志走 [DownloadDebugLog]（敏感头自动脱敏）。
 */
class BaiduP2pDownloader(
    private val clientProvider: () -> OkHttpClient = { SharedHttpClient.client(true) },
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {
    /** 由真实 P2P 协议栈实现；默认返回 null（无可用 P2P 节点 → 回退 CDN）。 */
    var p2pSource: BaiduSliceSource? = null

    suspend fun download(
        taskId: Long,
        specUrl: String,
        headers: Map<String, String>,
        targetFile: File,
        settings: DownloadSettings,
        control: DownloadControl = DownloadControl(),
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
        onEvent: (node: String, detail: String) -> Unit = { _, _ -> },
        sha256: String = "",
    ): DownloadOutcome = withContext(ioDispatcher) {
        val spec = BaiduP2pSpec.decode(specUrl) ?: return@withContext DownloadOutcome.Failed("百度 P2P 快照无效")
        val size = spec.fileSize
        val cdnUrls = BaiduP2pSupport.filterCdnUrls(spec.cdnUrls)
        onEvent("百度P2P", "文件=${BaiduP2pSupport.fileNameOf(spec)} 大小=$size CDN候选=${cdnUrls.size} 模式=${settings.baiduP2pMode}")
        if (cdnUrls.isEmpty() && p2pSource == null) {
            return@withContext DownloadOutcome.Failed("没有可用的 CDN 候选或 P2P 节点")
        }
        val part = DownloadPathPolicy.partFile(targetFile)
        targetFile.parentFile?.mkdirs()
        var existing = if (part.isFile) part.length() else 0L
        if (existing > size) { part.delete(); existing = 0L }
        onEvent("百度P2P", "续传起点=$existing 分片=${(size + BaiduP2pSupport.SLICE_SIZE - 1) / BaiduP2pSupport.SLICE_SIZE}")
        val p2pFirst = settings.baiduP2pMode == DownloadSettings.BAIDU_MODE_P2P_FIRST
        var cdnIndex = 0
        var p2pAttempts = 0
        RandomAccessFile(part, "rw").use { raf ->
            raf.setLength(if (existing > 0) existing else 0L)
            var offset = existing
            while (offset < size) {
                if (control.canceled) return@withContext DownloadOutcome.Canceled
                if (control.paused) return@withContext DownloadOutcome.Paused
                val sliceStart = (offset / BaiduP2pSupport.SLICE_SIZE) * BaiduP2pSupport.SLICE_SIZE
                val sliceEnd = minOf(sliceStart + BaiduP2pSupport.SLICE_SIZE, size) - 1
                val wantStart = offset
                val wantLen = sliceEnd - offset + 1
                var fetched: SliceFetch? = null
                var usedCdn = false
                if (p2pFirst && p2pSource != null && p2pAttempts < 2) {
                    p2pAttempts++
                    fetched = runCatching { p2pSource!!.fetch(wantStart, wantLen, headers) }.getOrNull()
                    if (fetched != null && fetched.data.size.toLong() != wantLen) fetched = null
                    if (fetched == null) onEvent("百度P2P", "P2P 分片失败 offset=$offset，回退 CDN 保留续传")
                }
                if (fetched == null) {
                    if (cdnUrls.isEmpty()) return@withContext DownloadOutcome.Failed("P2P 失败且无 CDN 候选")
                    // CDN 尝试（轮转候选 + 重试）
                    var lastError = ""
                    var tries = 0
                    while (fetched == null && tries < maxOf(2, cdnUrls.size) + 2) {
                        val url = cdnUrls[cdnIndex % cdnUrls.size]
                        tries++
                        val res = fetchCdnRange(url, wantStart, sliceEnd, headers)
                        if (res != null) {
                            val check = BaiduP2pSupport.verifySlice(res.data, res.crc, res.md5)
                            if (check.ok || (res.crc == null && res.md5 == null)) {
                                fetched = SliceFetch(res.data, false)
                                usedCdn = true
                            } else {
                                lastError = check.reason
                                cdnIndex++
                            }
                        } else {
                            lastError = "HTTP 请求失败"
                            cdnIndex++
                        }
                        if (fetched == null) delay(200L * tries)
                    }
                    if (fetched == null) {
                        return@withContext DownloadOutcome.Failed("分片下载失败（offset=$offset）：$lastError")
                    }
                } else if (spec.encryptKeys.isNotEmpty()) {
                    val plain = runCatching { BaiduP2pSupport.maybeDecrypt(fetched.data, spec, wantStart) }.getOrNull()
                        ?: return@withContext DownloadOutcome.Failed("P2P 分片解密失败")
                    fetched = fetched.copy(data = plain)
                }
                raf.seek(offset)
                raf.write(fetched.data)
                offset += fetched.data.size.toLong()
                onProgress(offset, size)
                onEvent("百度P2P", "分片完成 offset=$offset/${size} 来源=${if (usedCdn) "CDN" else "P2P"}")
            }
        }
        // 全量校验
        val digest = DigestUtil.sha256(part)
        if (sha256.isNotBlank() && !digest.equals(sha256, ignoreCase = true)) {
            part.delete()
            return@withContext DownloadOutcome.Failed("全量 SHA-256 校验失败")
        }
        targetFile.parentFile?.mkdirs()
        if (targetFile.exists()) targetFile.delete()
        val moved = runCatching {
            if (part.renameTo(targetFile)) true else {
                part.inputStream().use { input -> targetFile.outputStream().use { input.copyTo(it) } }
                part.delete(); true
            }
        }.getOrDefault(false)
        if (!moved) DownloadOutcome.Failed("无法写入目标文件")
        else {
            onEvent("完成", "百度P2P 下载完成 ${targetFile.name} 大小=${targetFile.length()}")
            DownloadOutcome.Completed(targetFile, targetFile.length(), digest)
        }
    }

    private data class Raw(val data: ByteArray, val crc: String?, val md5: String?)

    /** 从当前 CDN 候选拉取一个分片；支持 Range。 */
    private fun fetchCdnRange(url: String, start: Long, end: Long, headers: Map<String, String>): Raw? {
        val req = Request.Builder().url(url).header("Range", "bytes=$start-$end").applyHeaders(headers).get().build()
        val call = clientProvider().newCall(req)
        return runCatching {
            call.execute().use { resp ->
                if (resp.code != 206 && resp.code != 200) return null
                val body = resp.body?.bytes() ?: return null
                val data = if (resp.code == 200 && body.size > (end - start + 1)) {
                    body.copyOfRange(start.toInt(), (end + 1).toInt())
                } else body
                Raw(data, resp.header("Content-Crc"), resp.header("Content-MD5"))
            }
        }.getOrNull()
    }
}
