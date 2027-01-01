// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：Gopeed 进程宿主启动参数单测（仅回环监听 / 端口 / 独立存储目录）。
package com.yunx.desktop.platform.proc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GopeedProcessHostTest {

    @Test
    fun argsBindLoopbackOnlyWithPortAndStorage() {
        val exe = File("C:/data/gopeed/bin/gopeed.exe")
        val storage = File("C:/data/gopeed/storage")
        val args = GopeedProcessHost.buildArgs(exe, 37099, storage)
        assertEquals(exe.absolutePath, args[0])
        assertEquals("-A", args[1])
        assertEquals("127.0.0.1", args[2])
        assertEquals("-P", args[3])
        assertEquals("37099", args[4])
        assertEquals("-d", args[5])
        assertEquals(storage.absolutePath, args[6])
        // 不允许出现 0.0.0.0（对外监听）
        assertTrue(args.none { it == "0.0.0.0" })
    }

    @Test
    fun notInstalledStateReflectsExePresence() {
        // 未导入内核时 isInstalled=false（测试环境数据目录无 gopeed.exe）
        GopeedProcessHost.syncInstalledState()
        assertEquals(GopeedProcessHost.isInstalled(), GopeedProcessHost.state.value == GopeedProcessHost.State.INSTALLED ||
            GopeedProcessHost.state.value == GopeedProcessHost.State.RUNNING)
    }
}
