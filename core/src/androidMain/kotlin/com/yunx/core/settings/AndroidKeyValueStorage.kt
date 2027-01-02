// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — Android 设置持久化
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../data/prefs/SettingsRepository.kt (SharedPreferences)
// references/yunx_flutter/lib/data/settings/app_settings.dart (Drift settings 表)
package com.yunx.core.settings

import android.content.SharedPreferences
import com.yunx.core.storage.KeyValueStorage

/** Android 版：SharedPreferences 实现统一 KeyValueStorage；旧键由 SettingsSchemaMigration 转换。 */
class AndroidPreferencesStorage(private val prefs: SharedPreferences) : KeyValueStorage {
    override fun read(key: String): String? = runCatching { prefs.all[key]?.toString() }.getOrNull()
    override fun write(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    override fun remove(key: String) { prefs.edit().remove(key).apply() }
    override fun keys(): Set<String> = runCatching { prefs.all.keys.toSet() }.getOrDefault(emptySet())
    override fun snapshot(): Map<String, String> = keys().associateWith { read(it).orEmpty() }
}

/**
 * Room/Drift settings 表实现（Flutter 版迁移共存期用）。
 * DAO 由 AI-1 的 Room 数据库提供，此处只做接口适配，不碰别人目录。
 */
class AndroidSettingsDaoStorage(private val dao: com.yunx.core.storage.migrations.YunxDbSchema.SettingsDao) : KeyValueStorage {
    override fun read(key: String): String? = dao.all()[key]
    override fun write(key: String, value: String) = dao.upsert(key, value)
    override fun remove(key: String) = dao.delete(key)
    override fun keys(): Set<String> = dao.all().keys
    override fun snapshot(): Map<String, String> = dao.all()
}
