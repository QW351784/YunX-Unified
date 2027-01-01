// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 来源：references/YunX-Desktop util/Log.kt（04bdd5c）——AI-2 移植适配版。
// 差异：统一工程里日志落盘/轮转/脱敏由 AI-5 DiagnosticLog 统一负责（六模块、2MB×5 轮转、限流），
//       本门面只做转发 + 绑定前的 stdout 兜底，不再自带文件轮转，避免两套日志体系并存。
package com.yunx.desktop.platform.log

import com.yunx.core.api.DiagModule
import com.yunx.core.api.DiagnosticLog

/**
 * 桌面侧日志门面：与 android.util.Log 同签名（i/d/w/e），移植代码仅需替换 import。
 *
 * 合并时由 MainAgent 调用 [bind] 注入 AI-5 的 DiagnosticLog 实现；
 * 绑定前仅输出 stdout（不落盘；「诊断关闭零落盘」由 AI-5 侧保证）。
 * 凭证/Token 脱敏由 AI-5 LogRedactor 在落盘前统一执行，本门面不做二次落盘。
 */
object PlatformLog {

    @Volatile
    private var sink: DiagnosticLog? = null

    /** 注入统一诊断日志实现（MainAgent 合并时调用一次） */
    fun bind(log: DiagnosticLog) {
        sink = log
    }

    fun i(tag: String, msg: String) = write(DiagModule.OPERATION, "I", tag, msg, null)
    fun d(tag: String, msg: String) = write(DiagModule.OPERATION, "D", tag, msg, null)
    fun w(tag: String, msg: String) = write(DiagModule.OPERATION, "W", tag, msg, null)
    fun e(tag: String, msg: String) = write(DiagModule.OPERATION, "E", tag, msg, null)
    fun e(tag: String, msg: String, tr: Throwable) = write(DiagModule.OPERATION, "E", tag, msg, tr)

    /** 网络模块日志（GitHub / 镜像测速 / 桥接等） */
    fun net(tag: String, msg: String) = write(DiagModule.NETWORK, "I", tag, msg, null)

    private fun write(module: DiagModule, level: String, tag: String, msg: String, tr: Throwable?) {
        val s = sink
        if (s != null) {
            s.log(module, tag, if (tr != null) "$msg\n${tr.stackTraceToString()}" else msg, tr)
        } else {
            println("${java.time.LocalDateTime.now()} $level/$tag: $msg")
            tr?.printStackTrace()
        }
    }
}
