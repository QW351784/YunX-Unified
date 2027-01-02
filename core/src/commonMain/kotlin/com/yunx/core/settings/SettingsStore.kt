// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 统一设置读写（唯一对外入口）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/yunx_flutter/lib/data/settings/app_settings.dart (load / _write 容错)
// references/YunX-Desktop/.../data/prefs/SettingsRepository.kt (归一化与联动)
package com.yunx.core.settings

import com.yunx.core.storage.KeyValueStorage

/** 其他 4 项只依赖此接口；禁止直接读 KeyValueStorage 或别人的 Repository。 */
interface SettingsStore {
    fun get(key: String): String
    fun getBoolean(key: String): Boolean
    fun getInt(key: String): Int
    fun getLong(key: String): Long
    fun set(key: String, value: String): SetResult
    fun setBoolean(key: String, value: Boolean): SetResult = set(key, value.toString())
    fun observe(listener: (key: String, value: String) -> Unit): () -> Unit
    fun snapshot(): Map<String, String>
    fun resetToDefaults(group: String? = null)
}

/** 写入结果：非法值不落盘，需要二次确认的项返回 [SetResult.CONFIRM_REQUIRED]。 */
enum class SetResult { OK, UNCHANGED, CONFIRM_REQUIRED, INVALID }

/** 二次确认放行凭证：UI 弹窗确认后调用 [ValidatingSettingsStore.confirm] 重新提交。 */
class SettingsConfirmation(private val store: ValidatingSettingsStore, private val key: String, private val value: String) {
    fun apply(): SetResult = store.set(key, value, confirmed = true)
}

/**
 * 校验型设置仓库：
 * ① 未知键拒绝；② 非法/越界值按 schema 归一化回落；③ 风险项要求二次确认；
 * ④ 关闭 C1 强制关闭 C2；⑤ 平台专属项按当前平台过滤；⑥ 变更通知观察者；
 * ⑦ 持久化失败保持运行态（写异常不外抛，与上游容错口径一致）。
 */
class ValidatingSettingsStore(
    private val storage: KeyValueStorage,
    private val platform: SettingPlatform = SettingPlatform.BOTH,
) : SettingsStore {
    private val listeners = mutableListOf<(String, String) -> Unit>()
    private val cache = LinkedHashMap<String, String>()

    init {
        // 只载入 schema 已知键，旧键由 SettingsSchemaMigration 先行转换，不在这里猜测。
        SettingsSchema.keys().forEach { key -> storage.read(key)?.let { cache[key] = SettingsSchema.normalize(key, it) } }
    }

    override fun get(key: String): String = cache[key] ?: SettingsSchema.spec(key)?.default.orEmpty()
    override fun getBoolean(key: String): Boolean = get(key).equals("true", ignoreCase = true)
    override fun getInt(key: String): Int = get(key).toIntOrNull() ?: SettingsSchema.spec(key)?.default?.toIntOrNull() ?: 0
    override fun getLong(key: String): Long = get(key).toLongOrNull() ?: SettingsSchema.spec(key)?.default?.toLongOrNull() ?: 0L

    override fun set(key: String, value: String): SetResult = set(key, value, confirmed = false)

    fun set(key: String, value: String, confirmed: Boolean): SetResult {
        val spec = SettingsSchema.spec(key) ?: return SetResult.INVALID
        if (!visible(spec)) return SetResult.INVALID
        val normalized = SettingsSchema.normalize(key, value)
        SettingsSchema.validate(key, normalized)?.let { return SetResult.INVALID }
        if (spec.requireConfirmation && !confirmed && normalized != get(key)) {
            return SetResult.CONFIRM_REQUIRED
        }
        if (get(key) == normalized) return SetResult.UNCHANGED
        commit(key, normalized)
        // C1 关 ⇒ C2 无效（与桌面版 multiSourceActive / disableMultiSource 同口径）
        if (key == SettingsKeys.MULTI_ACCOUNT_DOWNLOAD_ENABLED && normalized == "false" && getBoolean(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED)) {
            commit(SettingsKeys.MULTI_SOURCE_DOWNLOAD_ENABLED, "false")
        }
        return SetResult.OK
    }

    /** 二次确认请求：返回一个可调用的凭证，UI 确认后 apply()。 */
    fun requestConfirmation(key: String, value: String): SettingsConfirmation = SettingsConfirmation(this, key, value)

    private fun commit(key: String, value: String) {
        cache[key] = value
        runCatching { storage.write(key, value) }
        listeners.toList().forEach { runCatching { it(key, value) } }
    }

    override fun observe(listener: (String, String) -> Unit): () -> Unit {
        listeners.add(listener)
        return { listeners.remove(listener) }
    }

    override fun snapshot(): Map<String, String> =
        SettingsSchema.specs.filter { visible(it) }.associate { it.key to get(it.key) }

    override fun resetToDefaults(group: String?) {
        SettingsSchema.specs.filter { visible(it) && it.resettable && (group == null || it.group.name.equals(group, true)) }
            .forEach { spec -> if (get(spec.key) != spec.default) commit(spec.key, spec.default) }
    }

    fun visible(spec: SettingSpec): Boolean = spec.platform == SettingPlatform.BOTH || spec.platform == platform || platform == SettingPlatform.BOTH

    /** 按分组枚举当前平台可见项，两端设置页共用这份元数据。 */
    fun visibleSpecs(group: SettingGroup): List<SettingSpec> = SettingsSchema.ofGroup(group, platform)
}
