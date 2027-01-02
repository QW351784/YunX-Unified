/*
 * YunX (云析) - Unified shared core, stream 1 (file-backed accounts).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.account

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 账号持久化文件实现：`accounts.json`。
 *
 * 文件含 cookie/token 等凭证，调用方在 Android 上应放在应用私有目录（filesDir），
 * 不要把 file 路径写入日志。桌面端放在用户数据目录下。凭证不外发、不打印。
 */
class FileAccountStore(private val file: File) : AccountStore {

    private val lock = Any()
    private val delegate = InMemoryAccountStore()

    init {
        load()
    }

    private fun load() {
        val root = JsonFileSupport.readObject(file) ?: return
        val arr = root.optJSONArray("accounts") ?: return
        val records = ArrayList<AccountRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val platform = o.optString("platform").trim()
            if (id.isBlank() || platform.isBlank()) continue
            records += AccountRecord(
                id = id,
                platform = platform,
                nickname = o.optString("nickname"),
                isPrimary = o.optBoolean("isPrimary", false),
                remark = o.optString("remark"),
                updatedAt = o.optLong("updatedAt", 0L),
                credentials = o.optJSONObject("credentials").toStringMap(),
                extra = o.optJSONObject("extra").toStringMap(),
            )
        }
        // 先清掉 init 期间可能产生的状态，再按原顺序灌入；最后恢复原生主账号标志
        records.forEach { rec ->
            delegate.upsert(rec.copy(isPrimary = false))
        }
        records.filter { it.isPrimary }.forEach { delegate.setPrimary(it.id) }
        if (records.isNotEmpty() && delegate.all().none { it.isPrimary }) {
            // 文件里没有任何主账号标记（旧数据）：按平台为首个可用账号补主账号
            records.map { it.platform }.distinct().forEach { p ->
                delegate.primary(p)?.let { delegate.setPrimary(it.id) }
            }
        }
    }

    private fun persist() {
        val arr = JSONArray()
        delegate.all().forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("platform", r.platform)
                    .put("nickname", r.nickname)
                    .put("isPrimary", r.isPrimary)
                    .put("remark", r.remark)
                    .put("updatedAt", r.updatedAt)
                    .put("credentials", JSONObject(r.credentials as Map<*, *>))
                    .put("extra", JSONObject(r.extra as Map<*, *>))
            )
        }
        JsonFileSupport.writeObject(file, JSONObject().put("version", 1).put("accounts", arr))
    }

    override fun all(platform: String?): List<AccountRecord> = delegate.all(platform)

    override fun get(id: String): AccountRecord? = delegate.get(id)

    override fun primary(platform: String): AccountRecord? = delegate.primary(platform)

    override fun upsert(record: AccountRecord) = synchronized(lock) {
        delegate.upsert(record)
        persist()
    }

    override fun remove(id: String): Boolean = synchronized(lock) {
        val removed = delegate.remove(id)
        if (removed) persist()
        removed
    }

    override fun setPrimary(id: String) = synchronized(lock) {
        delegate.setPrimary(id)
        persist()
    }

    override fun clear() = synchronized(lock) {
        delegate.clear()
        persist()
    }

    private fun JSONObject?.toStringMap(): Map<String, String> {
        if (this == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        keys().forEach { k -> out[k] = optString(k) }
        return out
    }
}
