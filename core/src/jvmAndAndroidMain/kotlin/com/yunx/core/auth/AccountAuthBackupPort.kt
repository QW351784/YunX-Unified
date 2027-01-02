/*
 * YunX-Unified (云析) · AGPL-3.0-or-later
 * 认证备份端口实现（.yunx 导出/导入），供 Windows 桌面端与 Android 端设置页使用。
 * Copyright (C) 2026 CYQawa, tidain, YunX contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.auth

import com.yunx.core.account.AccountStore
import com.yunx.core.settings.AuthBackupPort
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把 [AuthBackupService] 接到设置页 [AuthBackupPort]：
 * - 导出走 PBKDF2-HMAC-SHA256 + AES-GCM 加密（口令至少 8 位，与旧三端 .yunx 兼容），生成
 *   `<targetDir>/yunx-auth-backup-<yyyyMMdd-HHmmss>.yunx`；
 * - 导入读取文件内容后交给 [AuthBackupService.import]（自动识别加密/明文），返回恢复账号数。
 */
class AccountAuthBackupPort(private val store: AccountStore) : AuthBackupPort {

    override fun export(passphrase: String, targetDir: String): Result<String> = runCatching {
        require(passphrase.length >= 8) { "口令至少 8 位" }
        val dir = File(targetDir)
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建备份目录：$targetDir")
        val content = AuthBackupService.exportEncrypted(store, passphrase)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var file = File(dir, "yunx-auth-backup-$stamp.yunx")
        var index = 1
        while (file.exists()) {
            file = File(dir, "yunx-auth-backup-$stamp-${index++}.yunx")
        }
        file.writeText(content, Charsets.UTF_8)
        file.absolutePath
    }

    override fun import(path: String, passphrase: String?): Result<Int> = runCatching {
        val file = File(path)
        if (!file.isFile) throw IllegalStateException("备份文件不存在：$path")
        val content = file.readText(Charsets.UTF_8).trim()
        if (content.isEmpty()) throw IllegalStateException("备份文件为空")
        val result = AuthBackupService.import(store, content, passphrase?.takeIf { it.isNotBlank() })
        result.restoredCount
    }
}
