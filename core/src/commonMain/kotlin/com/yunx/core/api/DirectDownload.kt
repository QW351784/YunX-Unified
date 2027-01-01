/*
 * YunX (云析) - Unified shared core.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.api

/**
 * 统一直链产物：解析层（第 1/3 项）产出，下载层（第 4 项）只读消费。
 *
 * `headers` 可能包含 Referer / UA / Cookie，只允许传给下载请求，禁止写入日志或历史。
 * `metadata` 为向后兼容的可选扩展（如夸克临时目录 cleanupDirFid、视频音轨/动态照片信息），
 * 消费方不认识的键必须忽略。
 */
data class DirectDownloadLink(
    val url: String,
    val fallbackUrls: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
    val fileName: String,
    val sizeBytes: Long = -1,
    val mime: String? = null,
    val platform: String,
    val sourceKind: String,
    val previewUrl: String? = null,
    val metadata: Map<String, String> = emptyMap(),
)
