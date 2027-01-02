/*
 * YunX (云析) - Unified shared core, stream 1 (JSON file persistence helper).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.account

import org.json.JSONObject
import java.io.File

/**
 * 轻量 JSON 文件存储：仅依赖 org.json，Android (minSdk 24) 与桌面 JVM 都能用。
 * - 先写 `<name>.tmp` 再 rename，避免中途断电产生半截 JSON；
 * - 读到损坏 JSON 时把原文件改名为 `<name>.corrupt` 后按空数据启动，不阻塞应用。
 */
internal object JsonFileSupport {

    fun readObject(file: File): JSONObject? {
        if (!file.exists() || !file.isFile) return null
        return try {
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (_: Throwable) {
            runCatching {
                val backup = File(file.parentFile, file.name + ".corrupt")
                if (backup.exists()) backup.delete()
                file.renameTo(backup)
            }
            null
        }
    }

    fun writeObject(file: File, obj: JSONObject) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmp = File(parent, file.name + ".tmp")
        tmp.writeText(obj.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(obj.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
