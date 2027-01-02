// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — AI-5 服务装配（两端 App 启动入口）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX/.../App.kt、references/YunX-Desktop/.../Main.kt（启动装配口径）
// 说明: 合并顺序 AI-5 第一，本类不依赖其他 AI 的业务实现；需要 AI-1/2/3/4 能力的端口以接口注入。
package com.yunx.core.settings

import com.yunx.core.announcement.AnnouncementApiClient
import com.yunx.core.announcement.AnnouncementController
import com.yunx.core.announcement.AnnouncementReadDao
import com.yunx.core.announcement.AnnouncementReadStore
import com.yunx.core.api.DiagnosticLog
import com.yunx.core.diagnostics.DefaultDiagnosticLog
import com.yunx.core.diagnostics.DiagnosticLogViewModel
import com.yunx.core.diagnostics.DiagnosticZipExporter
import com.yunx.core.i18n.StringCatalog
import com.yunx.core.i18n.StringResourceResolver
import com.yunx.core.i18n.ThemeController
import com.yunx.core.settings.AuthBackupCoordinator
import com.yunx.core.settings.AuthBackupPort
import com.yunx.core.storage.Clock
import com.yunx.core.storage.DirectLogDispatcher
import com.yunx.core.storage.FileAccess
import com.yunx.core.storage.HttpTransport
import com.yunx.core.storage.KeyValueStorage
import com.yunx.core.storage.LegacyCrypto
import com.yunx.core.storage.LogDispatcher
import com.yunx.core.storage.ZipFactory
import com.yunx.core.storage.migrations.LegacyAccountSink
import com.yunx.core.storage.migrations.LegacyMigrator
import com.yunx.core.storage.migrations.NoopLegacyAccountSink
import com.yunx.core.storage.migrations.StorageMigrator
import com.yunx.core.support.OnboardingController
import com.yunx.core.support.SupportController

/** 平台注入项（由 androidMain / jvmMain 的 actual 工厂构造）。 */
data class YunXPlatformServices(
    val storage: KeyValueStorage,
    val files: FileAccess,
    val clock: Clock,
    val http: HttpTransport,
    val zipFactory: ZipFactory,
    val stringResources: StringResourceResolver,
    val announcementApi: AnnouncementApiClient,
    val readDao: AnnouncementReadDao,
    val diagnosticDispatcher: LogDispatcher = DirectLogDispatcher,
    val legacyCrypto: LegacyCrypto = object : LegacyCrypto { override fun decrypt(purpose: String, stored: String): String? = null },
    val accountSink: LegacyAccountSink = NoopLegacyAccountSink,
    val authBackup: AuthBackupPort? = null,
    val pid: Long = -1L,
    val dataDir: String = "/data",
    val filesDir: String = "/data/files",
    val cacheDir: String = "/data/cache",
    val appVersion: String = "1.0.0",
    val platformName: String = "jvm",
    val platform: SettingPlatform = SettingPlatform.BOTH,
)

/** 一处装配，两端直接复用；所有对象都实现冻结契约（SettingsStore / DiagnosticLog）。 */
class YunXServices(private val p: YunXPlatformServices) {
    val appVersion: String get() = p.appVersion
    val settings: SettingsStore by lazy {
        SettingsSchemaMigration.migrate(p.storage)
        ValidatingSettingsStore(p.storage, p.platform)
    }
    val repository: SettingsRepository by lazy { SettingsRepository(settings) }
    val diagnosticLog: DiagnosticLog by lazy {
        DefaultDiagnosticLog(settings, p.files, p.clock, p.diagnosticDispatcher, "${p.dataDir}/diagnostic_logs", p.pid)
    }
    val diagnostics: DefaultDiagnosticLog get() = diagnosticLog as DefaultDiagnosticLog
    val logExporter: DiagnosticZipExporter by lazy {
        DiagnosticZipExporter(p.files, p.zipFactory, diagnostics, "${p.cacheDir}/logs", p.filesDir, p.appVersion, p.platformName, p.clock)
    }
    val logViewModel: DiagnosticLogViewModel by lazy { DiagnosticLogViewModel(p.files, diagnostics, logExporter, p.filesDir) }
    val strings: StringCatalog by lazy { StringCatalog.create(SettingsPlatform.languageOf(settings), p.stringResources) }
    val theme: ThemeController by lazy { ThemeController(settings) }
    val pageModel: SettingsPageModel by lazy { SettingsPageModel(settings as ValidatingSettingsStore) { key -> strings[key] } }
    val announcementReadStore: AnnouncementReadStore by lazy { AnnouncementReadStore(p.readDao, settings) }
    val announcements: AnnouncementController by lazy { AnnouncementController(p.announcementApi, announcementReadStore, p.clock) }
    val support: SupportController by lazy { SupportController(p.http, p.files, settings) }
    val onboarding: OnboardingController by lazy { OnboardingController(settings, p.platform) }
    val authBackup: AuthBackupCoordinator? by lazy { p.authBackup?.let { AuthBackupCoordinator(it, settings, p.files) } }
    val legacyMigrator: LegacyMigrator by lazy { LegacyMigrator(p.storage, p.files, p.clock, p.legacyCrypto, p.accountSink) }
    val storageMigrator: StorageMigrator by lazy { StorageMigrator(p.files, p.storage) }
}

/** 平台判定（供 SettingsStore 的可见性过滤与平台文案）。 */
object SettingsPlatform {
    fun languageOf(store: SettingsStore) = com.yunx.core.i18n.AppLanguage.fromTag(store.get(SettingsKeys.LANGUAGE))
}
