// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// Android 平台宿主统一门面：向 AI-1/2/4/5 暴露权限/SAF/MediaStore/深链接/磁贴/悬浮宿主/Manifest 合并。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: docs/YunX-Unified分工说明.md §5 (AI-3 额外向其他项提供 Android 平台接口)
package com.yunx.android.platform.android

import android.content.Context

/** 冻结给其他 AI 的平台能力端口（只在本目录实现，不在对方目录写代码）。 */
interface AndroidPlatformPorts {
    fun permissions(): PermissionGuide
    fun storageDirs(): StorageDirs
    fun linkOpenTargets(): LinkOpenTargets
    fun mediaStore(): MediaStoreSaver
    fun apkInstaller(): ApkInstaller
    fun systemShare(): SystemShare
    fun tile(): DownloadTileBridge
    fun floatResolve(): FloatResolveHost
    fun dynamicIcon(): DynamicIcon
    fun crashTest(): CrashTestLauncher
    fun battery(): BatteryOptimization
}

class AndroidPlatformServices(private val context: Context) : AndroidPlatformPorts {
    private val permissions by lazy { PermissionGuide(context) }
    private val storage by lazy { StorageDirs(context) }
    private val links by lazy { LinkOpenTargets(context) }
    private val media by lazy { MediaStoreSaver(context) }
    private val apk by lazy { ApkInstaller(context) }
    private val share by lazy { SystemShare(context) }
    private val tileBridge by lazy { DownloadTileBridge(context) }
    private val floatHost by lazy { FloatResolveHost(context) }
    private val icon by lazy { DynamicIcon(context) }
    private val crash by lazy { CrashTestLauncher(context) }
    private val batteryGuide by lazy { BatteryOptimization(context) }

    override fun permissions() = permissions
    override fun storageDirs() = storage
    override fun linkOpenTargets() = links
    override fun mediaStore() = media
    override fun apkInstaller() = apk
    override fun systemShare() = share
    override fun tile() = tileBridge
    override fun floatResolve() = floatHost
    override fun dynamicIcon() = icon
    override fun crashTest() = crash
    override fun battery() = batteryGuide

    /** 系统取色Provider 的宿主注入（AI-5 CONTRACT_CHANGES 登记的 SystemSeedColorProvider）。 */
    fun bindSeedColor(provider: () -> Long) {
        com.yunx.core.cloud.AndroidCloudHost.seedColorProvider = provider
    }
}
