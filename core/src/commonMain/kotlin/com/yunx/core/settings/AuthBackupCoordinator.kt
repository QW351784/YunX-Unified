// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 认证备份导入导出入口（设置页用）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../AuthBackupManager.kt、references/yunx_flutter/lib/data/backup/ *
// references/yunx_flutter/lib/features/settings/auth_backup_dialogs.dart
// 说明: .yunx 采用 PBKDF2+AES-GCM 兼容旧三端，实际加解密由 AI-1 的 account/auth 提供；
// AI-5 只负责设置页入口、口令校验、结果状态与目录偏好，不碰别人的业务目录。
package com.yunx.core.settings

import com.yunx.core.storage.FileAccess

/** AI-1 需实现的认证备份接口（签名与旧三端 .yunx 兼容）。 */
interface AuthBackupPort {
    /** 至少 8 位口令导出；返回文件路径。 */
    fun export(passphrase: String, targetDir: String): Result<String>
    /** 加密或明文备份导入；返回导入账号数。 */
    fun import(path: String, passphrase: String?): Result<Int>
}

/** 导入导出结果，供两端设置页显示。 */
data class BackupUiState(val busy: Boolean = false, val message: String? = null, val success: Boolean = false)

class AuthBackupCoordinator(
    private val port: AuthBackupPort,
    private val store: SettingsStore,
    private val files: FileAccess,
) {
    /** 口令规则与旧三端一致：至少 8 位。 */
    fun validatePassphrase(passphrase: String): String? = when {
        passphrase.length < 8 -> "口令至少 8 位"
        passphrase.isBlank() -> "口令不能为空"
        else -> null
    }

    fun export(passphrase: String, targetDir: String? = null): BackupUiState {
        validatePassphrase(passphrase)?.let { return BackupUiState(message = it) }
        val dir = targetDir?.takeIf { it.isNotEmpty() } ?: store.get(SettingsKeys.AUTH_BACKUP_DIR)
        if (dir.isEmpty()) return BackupUiState(message = "请先选择备份保存目录")
        if (!files.exists(dir) && !files.mkdirs(dir)) return BackupUiState(message = "无法创建备份目录")
        return port.export(passphrase, dir).fold(
            onSuccess = { path ->
                store.set(SettingsKeys.AUTH_BACKUP_DIR, path.substringBeforeLast('/'))
                BackupUiState(message = "已导出认证备份", success = true)
            },
            onFailure = { BackupUiState(message = it.message ?: "导出失败") },
        )
    }

    fun import(path: String, passphrase: String?): BackupUiState {
        if (!files.isFile(path)) return BackupUiState(message = "备份文件不存在")
        if (!passphrase.isNullOrEmpty()) validatePassphrase(passphrase)?.let { return BackupUiState(message = it) }
        return port.import(path, passphrase?.takeIf { it.isNotEmpty() }).fold(
            onSuccess = { count -> BackupUiState(message = "已恢复 $count 个账号", success = true) },
            onFailure = { BackupUiState(message = it.message ?: "导入失败") },
        )
    }
}
