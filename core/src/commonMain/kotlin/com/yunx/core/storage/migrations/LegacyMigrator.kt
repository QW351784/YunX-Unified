// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 旧三端迁移编排（幂等 + 两次启动校验）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/yunx_flutter/lib/data/auth/legacy_migrator.dart (runIfNeeded / _alreadyImported)
// docs/YunX五路并行任务分工_均分版.md AI-5 第 3 项
package com.yunx.core.storage.migrations

import com.yunx.core.settings.SettingsKeys
import com.yunx.core.settings.SettingsSchemaMigration
import com.yunx.core.storage.Clock
import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.KeyValueStorage
import com.yunx.core.storage.LegacyCrypto

/** 迁移后的统一账号记录（交给 AI-1 的账号仓库；这里不落业务表）。 */
data class LegacyAccount(
    val id: String,
    val platform: String,
    val nickname: String,
    val kind: CredentialKind,
    val credential: Map<String, String>,
    val remark: String = "",
    val primary: Boolean = false,
    val invalid: Boolean = false,
)

/** AI-1 需要实现的账号写入口；未接入时可用 NoopLegacyAccountSink 做迁移演练。 */
interface LegacyAccountSink { fun upsert(account: LegacyAccount) }
object NoopLegacyAccountSink : LegacyAccountSink {
    override fun upsert(account: LegacyAccount) = Unit
}

/** 旧库只读表访问（Android/Flutter Room、Windows sqlite 各端实现）。 */
interface LegacyTableReader {
    fun tables(): Set<String>
    fun rows(table: String): List<Map<String, String>>
    fun close()
}
object EmptyLegacyTableReader : LegacyTableReader {
    override fun tables(): Set<String> = emptySet()
    override fun rows(table: String): List<Map<String, String>> = emptyList()
    override fun close() = Unit
}

/** 单次来源迁移结果。 */
data class OriginMigrationReport(
    val origin: LegacyOrigin,
    val imported: Int = 0,
    val invalid: Int = 0,
    val skipped: Int = 0,
    val settingsMigrated: Int = 0,
    val backupFiles: Int = 0,
    val verified: Boolean = false,
    val state: MigrationState = MigrationState.NONE,
    val errors: List<String> = emptyList(),
)

/** 两次启动校验状态机。 */
enum class MigrationState { NONE, PENDING_FIRST_BOOT, DONE, RETRY }

/** 全量报告。 */
data class MigrationReport(
    val origins: List<OriginMigrationReport>,
    val schemaFromVersion: Int,
    val schemaToVersion: Int,
) {
    val totalImported: Int get() = origins.sumOf { it.imported }
    val totalInvalid: Int get() = origins.sumOf { it.invalid }
    val allVerified: Boolean get() = origins.all { it.verified || it.state == MigrationState.NONE }
}

/** 每个来源独立标记，互不干扰；fingerprint 用「账号数:设置键数:备份数」做二次启动校验。 */
class MigrationMarkers(private val storage: KeyValueStorage) {
    fun state(origin: LegacyOrigin): MigrationState =
        runCatching { MigrationState.valueOf(storage.read("legacy.${origin.name}.state").orEmpty()) }.getOrDefault(MigrationState.NONE)
    fun fingerprint(origin: LegacyOrigin): String = storage.read("legacy.${origin.name}.fingerprint") ?: ""
    fun mark(origin: LegacyOrigin, state: MigrationState, fingerprint: String) {
        storage.write("legacy.${origin.name}.state", state.name)
        storage.write("legacy.${origin.name}.fingerprint", fingerprint)
    }
}

/**
 * 启动装配：schema 版本迁移 → 各来源业务迁移 → 二次启动校验。
 * 任何一步异常都只记录诊断信息、不阻断启动（与 Flutter runIfNeeded 的容错口径一致）。
 */
class LegacyMigrator(
    private val storage: KeyValueStorage,
    private val files: FileAccess,
    private val clock: Clock,
    private val crypto: LegacyCrypto,
    private val accountSink: LegacyAccountSink,
    private val markers: MigrationMarkers = MigrationMarkers(storage),
) {
    /** 只读打开旧库；各端注入真实实现（JVM 用 JDBC、Android 用 SQLiteDatabase）。 */
    var readerFactory: (String) -> LegacyTableReader = { EmptyLegacyTableReader }

    private val importer: (LegacyTableReader) -> OriginMigrationReport = { reader -> importRows(reader) }
    private val android by lazy { AndroidLegacyMigration(storage, files, readerFactory, importer) }
    private val flutter by lazy { FlutterLegacyMigration(storage, files, readerFactory, importer) }
    private val windows by lazy { WindowsLegacyMigration(storage, files, readerFactory, importer) }

    fun runOnBoot(sources: List<LegacySourceSet>): MigrationReport {
        // ★ 顺序不能颠倒：各来源先把旧偏好导入存储，最后才统一跑 schema 版本迁移，
        //   否则版本号已推进到最新，后导入的 snake_case 旧键就再也不会被转换。
        val reports = sources.map { source -> migrateOne(source) }
        val schema = SettingsSchemaMigration.migrate(storage)
        return MigrationReport(reports, schema.fromVersion, schema.toVersion)
    }

    /** 只用稳定量做指纹：本次写入数每次启动不同，不能进指纹。 */
    private fun stableFingerprint(source: LegacySourceSet): String =
        "${settingsVersion()}:${storage.keys().count { com.yunx.core.settings.SettingsSchema.contains(it) }}:${backupFiles(source).size}"

    private fun migrateOne(source: LegacySourceSet): OriginMigrationReport {
        val state = markers.state(source.origin)
        if (state == MigrationState.DONE) {
            return OriginMigrationReport(source.origin, verified = true, state = MigrationState.DONE)
        }
        if (state == MigrationState.PENDING_FIRST_BOOT) {
            // 第二次启动：只读校验，绝不重复导入账号
            val expected = markers.fingerprint(source.origin)
            if (expected == stableFingerprint(source)) {
                markers.mark(source.origin, MigrationState.DONE, expected)
                return OriginMigrationReport(source.origin, verified = true, state = MigrationState.DONE)
            }
            // 指纹不一致（旧文件被改动 / 上次导入不完整）：重新导入后再走首次流程
        }
        val report = try {
            when (source.origin) {
                LegacyOrigin.ANDROID -> android.migrate(source)
                LegacyOrigin.FLUTTER -> flutter.migrate(source)
                LegacyOrigin.WINDOWS -> windows.migrate(source)
            }
        } catch (t: Throwable) {
            OriginMigrationReport(source.origin, errors = listOf(t.message ?: t.toString()), state = MigrationState.RETRY)
        }
        // 第一次启动：只记 pending，第二次启动校验通过才落 done；不删改任何旧文件
        val next = if (report.errors.isEmpty()) MigrationState.PENDING_FIRST_BOOT else MigrationState.RETRY
        // 旧偏好已写入，先完成 schema 迁移再算指纹，保证两次启动口径一致
        SettingsSchemaMigration.migrate(storage)
        markers.mark(source.origin, next, stableFingerprint(source))
        return report.copy(verified = false, state = next)
    }

    /** 账号行通用处理器：旧 Keystore 密文解开失败时保留密文并标失效，绝不丢数据。 */
    fun importRows(reader: LegacyTableReader): OriginMigrationReport {
        val tables = reader.tables()
        var imported = 0
        var invalid = 0
        var skipped = 0
        LegacySources.TABLE_SPECS.forEach { spec ->
            if (spec.table !in tables) return@forEach
            reader.rows(spec.table).forEach { row ->
                val account = rowToAccount(spec, row, onInvalid = { invalid++ })
                if (account == null) skipped++ else {
                    accountSink.upsert(account)
                    imported++
                }
            }
        }
        return OriginMigrationReport(LegacyOrigin.ANDROID, imported, invalid, skipped)
    }

    private fun rowToAccount(spec: LegacyTableSpec, row: Map<String, String>, onInvalid: () -> Unit): LegacyAccount? {
        val rawId = row["id"] ?: return null
        val credential = LinkedHashMap<String, String>()
        var needsRelogin = false
        spec.fields.forEach { field ->
            var value = row[field.column].orEmpty()
            if (value.isEmpty()) return@forEach
            if (value.startsWith(LegacySources.ANDROID_CRYPTO_PREFIX)) {
                val decrypted = runCatching { crypto.decrypt(field.purposeField, value) }.getOrNull()
                if (decrypted == null) {
                    needsRelogin = true // 保留密文，不丢数据
                } else value = decrypted
            }
            credential[field.column] = value
        }
        if (credential.isEmpty()) return null
        if (needsRelogin) onInvalid()
        val platform = if (spec.platformColumn == null) spec.platform
            else "${spec.platform}:${row[spec.platformColumn].orEmpty()}"
        return LegacyAccount(
            id = "legacy:${spec.table}:$rawId",
            platform = platform,
            nickname = row["nickname"].orEmpty(),
            kind = spec.kind,
            credential = credential,
            remark = row["remark"].orEmpty(),
            primary = row["isPrimary"] == "1",
            invalid = needsRelogin,
        )
    }

    /** 目录是否存在（迁移来源探测用；不存在的来源直接标记完成，不反复重试）。 */
    fun hasFiles(source: LegacySourceSet): Boolean =
        files.exists(source.databaseDir) || files.exists(source.prefsDir) || source.extraDirs.any { files.exists(it) }

    /** 认证备份 .yunx 探测：PBKDF2+AES-GCM 兼容旧三端，导入由 AI-1 的 AuthBackupManager 执行。 */
    fun backupFiles(source: LegacySourceSet): List<String> {
        val name = if (source.origin == LegacyOrigin.ANDROID) LegacySources.ANDROID_AUTH_BACKUP else LegacySources.FLUTTER_AUTH_BACKUP
        return (listOf(source.prefsDir, source.databaseDir) + source.extraDirs)
            .map { dir -> "$dir/$name" }.filter { files.exists(it) }
    }

    fun currentTimeMillis(): Long = clock.nowMillis()
    fun settingsVersion(): Int = storage.read(SettingsKeys.SETTINGS_SCHEMA_VERSION)?.toIntOrNull() ?: 0
}
