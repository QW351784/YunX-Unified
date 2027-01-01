/*
 * YunX (云析) - Unified shared core.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.api

/**
 * 统一诊断日志契约（冻结 v0.1，见 docs/公共接口契约与工程结构.md §1.3）。
 *
 * 由第 5 项（AI-5）提供实现；其他项统一调用，不各自建日志系统。
 * 约定：关闭诊断模式时零落盘；落盘前必须脱敏（Authorization / Token / 快照）。
 */
enum class DiagModule { DB, CRYPTO, DOWNLOAD, WEBVIEW, NETWORK, OPERATION }

interface DiagnosticLog {
    fun log(module: DiagModule, tag: String, message: String, throwable: Throwable? = null)

    /** 仅诊断模式开启时落盘 */
    fun event(module: DiagModule, tag: String, message: String)
}
