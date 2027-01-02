// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 cloud 包
// 10 平台 Provider 注册表：平台 → 能力 → Provider，两端一致；未接入平台显示明确提示。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/yunx_flutter/lib/data/cloud/drive_providers.dart (createDriveProvider)
package com.yunx.core.cloud

data class ProviderRegistration(
    val platform: CloudPlatform,
    val spec: CloudProviderSpec?,
    val frozen: com.yunx.core.api.CloudProvider?,
) {
    val wired: Boolean get() = spec != null
}

/** 注册表：合并时主 AI 把 10 个平台实现一次性注入，页面通过 key 查询。 */
class CloudProviderRegistry(providers: List<CloudProviderSpec> = emptyList()) {
    private val map = LinkedHashMap<CloudPlatform, ProviderRegistration>()

    init {
        CloudPlatform.ALL.forEach { map[it] = ProviderRegistration(it, null, null) }
        providers.forEach { register(it) }
    }

    fun register(spec: CloudProviderSpec): ProviderRegistration {
        require(spec.capabilities.platform == spec.platform) { "能力矩阵与平台不一致" }
        val entry = ProviderRegistration(spec.platform, spec, CloudProviderAdapter(spec))
        map[spec.platform] = entry
        return entry
    }

    fun get(platform: CloudPlatform): ProviderRegistration = map.getValue(platform)
    fun get(key: String): ProviderRegistration? = CloudPlatform.fromKey(key)?.let(::get)
    fun spec(platform: CloudPlatform): CloudProviderSpec =
        get(platform).spec ?: throw CloudException("${platform.label}的 Provider 尚未接入，请在 CloudProviderRegistry 注册")
    fun frozen(platform: CloudPlatform): com.yunx.core.api.CloudProvider =
        get(platform).frozen ?: throw CloudException("${platform.label}的契约 Provider 尚未接入")

    fun wiredPlatforms(): List<CloudPlatform> = map.values.filter { it.wired }.map { it.platform }
    fun unwiredPlatforms(): List<CloudPlatform> = map.values.filterNot { it.wired }.map { it.platform }

    /** 验收：10 平台 × 11 能力，缺实现或缺原因逐条列出。 */
    fun audit(): List<String> = buildList {
        addAll(CloudCapabilities.audit())
        unwiredPlatforms().forEach { add("${it.key}: Provider 未注册") }
        CloudPlatform.ALL.forEach { platform ->
            CloudAction.entries.forEach { action ->
                val cell = CloudCapabilities.of(platform).action(action)
                if (!cell.supported && cell.reason == null) add("${platform.key}.${action.name}: 不支持且缺少原因")
            }
        }
    }
}
