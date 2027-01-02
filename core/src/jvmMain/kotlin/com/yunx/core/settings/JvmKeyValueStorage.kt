// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Windows/JVM 设置持久化
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../data/prefs/SettingsRepository.kt (java.util.prefs)
// references/YunX-Desktop/.../AppContext.kt (.properties 便携版)
package com.yunx.core.settings

import com.yunx.core.storage.KeyValueStorage
import java.io.File
import java.util.Properties
import java.util.prefs.Preferences

/** 安装版：java.util.prefs（键与旧桌面版保持一致，便于迁移）。 */
class JvmPreferencesStorage(
    private val prefs: Preferences = Preferences.userRoot().node("com/yunx/unified"),
) : KeyValueStorage {
    override fun read(key: String): String? = runCatching { prefs.get(key, null) }.getOrNull()
    override fun write(key: String, value: String) { runCatching { prefs.put(key, value); prefs.flush() } }
    override fun remove(key: String) { runCatching { prefs.remove(key); prefs.flush() } }
    override fun keys(): Set<String> = runCatching { prefs.keys().toSet() }.getOrDefault(emptySet())
    override fun snapshot(): Map<String, String> = keys().associateWith { read(it).orEmpty() }
}

/** 便携版 / 测试：.properties 文件（每次写回磁盘，保持旧注册表迁移可读）。 */
class JvmPropertiesStorage(private val file: File) : KeyValueStorage {
    private val props = Properties()
    init { if (file.isFile) runCatching { file.inputStream().use(props::load) } }
    override fun read(key: String): String? = props.getProperty(key)
    override fun write(key: String, value: String) { props.setProperty(key, value); flush() }
    override fun remove(key: String) { props.remove(key); flush() }
    override fun keys(): Set<String> = props.stringPropertyNames().toSet()
    override fun snapshot(): Map<String, String> = keys().associateWith { props.getProperty(it).orEmpty() }
    private fun flush() {
        runCatching {
            file.parentFile?.mkdirs()
            file.outputStream().use { props.store(it, "YunX-Unified settings") }
        }
    }
}
