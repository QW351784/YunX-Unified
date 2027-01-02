// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 支持开发者
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../ui/screens/SupportScreen.kt
// references/yunx_flutter/lib/features/support/developer_controller.dart
// references/YunX-Desktop/.../ui/screens/SupportScreen.kt
package com.yunx.core.support

import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.SettingsStore
import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.HttpTransport

/** 开发者/赞助信息条目。 */
data class DeveloperInfo(
    val name: String,
    val role: String,
    val avatarUrl: String?,
    val donateQrUrl: String?,
    val bio: String = "",
)

/** 网络失败本地兜底：缓存上次成功的列表，首次无缓存时用内置条目。 */
class SupportController(
    private val http: HttpTransport,
    private val files: FileAccess,
    private val settings: SettingsStore,
    private val endpoint: String = "https://yunx.cyqawa.os.kg/api/v1/developers",
    private val cachePath: String = "/cache/support/developers.txt",
) {
    private val localFallback = listOf(
        DeveloperInfo("CYQawa", "维护者", null, null, "云析 YunX 原作者"),
        DeveloperInfo("tidain", "桌面版维护者", null, null, "YunX-Desktop 维护者"),
    )

    /** 成功写缓存；失败回落缓存；再失败回落内置条目（永不空白页）。 */
    fun developers(): List<DeveloperInfo> {
        val response = runCatching { http.get(endpoint) }.getOrNull()
        if (response != null && response.code in 200..299 && response.body.isNotBlank()) {
            val parsed = parse(response.body)
            if (parsed.isNotEmpty()) {
                runCatching { files.writeText(cachePath, response.body) }
                return parsed
            }
        }
        return cached().takeIf { it.isNotEmpty() } ?: localFallback
    }

    private fun cached(): List<DeveloperInfo> = runCatching { parse(files.readText(cachePath).orEmpty()) }.getOrDefault(emptyList())

    /** 每行 `name|role|avatar|qr|bio`，字段可缺（服务端 JSON 由两端 UI 层转换后传入本格式）。 */
    fun parse(text: String): List<DeveloperInfo> = text.lines().mapNotNull { line ->
        if (line.isBlank() || line.startsWith("#")) return@mapNotNull null
        val parts = line.split('|')
        if (parts.isEmpty() || parts[0].isBlank()) return@mapNotNull null
        DeveloperInfo(parts[0].trim(), parts.getOrNull(1)?.trim().orEmpty(),
            parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() },
            parts.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() },
            parts.getOrNull(4)?.trim().orEmpty())
    }

    /** 赞赏码保存到下载目录（用户主动触发），结果只记布尔状态不写路径到日志。 */
    fun saveDonateQr(bytes: ByteArray, targetDir: String): Boolean = runCatching {
        files.mkdirs(targetDir)
        val encoder = Base64Lite.encode(bytes)
        files.writeText("$targetDir/yunx_donate_qr.b64", encoder)
        settings.setBoolean(SettingsKeys.SUPPORT_QR_SAVED, true)
        true
    }.getOrDefault(false)

    fun qrSaved(): Boolean = settings.getBoolean(SettingsKeys.SUPPORT_QR_SAVED)
}

/** 纯 Kotlin Base64（赞赏码/备份小文件编码，避免平台差异）。 */
object Base64Lite {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    fun encode(bytes: ByteArray): String = buildString {
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            val n = (b0 shl 16) or (b1 shl 8) or b2
            append(ALPHABET[(n shr 18) and 63]); append(ALPHABET[(n shr 12) and 63])
            append(if (i + 1 < bytes.size) ALPHABET[(n shr 6) and 63] else '=')
            append(if (i + 2 < bytes.size) ALPHABET[n and 63] else '=')
            i += 3
        }
    }
}
