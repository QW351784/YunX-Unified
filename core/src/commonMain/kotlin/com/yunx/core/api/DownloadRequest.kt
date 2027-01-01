/*
 * YunX (云析) - Unified shared core.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.api

/**
 * DASH 分轨（B 站高清音视频分离流）：第 1 项解析产出，第 4 项下载并合轨。
 *
 * 两路 headers 分别只用于各自的轨道请求；audioUrl 为 null 表示单轨（仅视频）。
 */
data class DashTracks(
    val videoUrl: String,
    val audioUrl: String? = null,
    val videoHeaders: Map<String, String> = emptyMap(),
    val audioHeaders: Map<String, String> = emptyMap(),
    val videoFileName: String? = null,
    val audioFileName: String? = null,
    val quality: String? = null,
)

/**
 * 详细命名上下文（`detailedFileNaming` 开启时由第 4 项拼文件名）。
 * 纯数据，不依赖解析层内部模型。
 */
data class VideoNamingContext(
    val title: String = "",
    val platform: String = "",
    val quality: String? = null,
    val author: String? = null,
    val index: Int? = null,
    val total: Int? = null,
    val extra: Map<String, String> = emptyMap(),
)

/**
 * 统一下载请求（第 1/3 项产出 DirectDownloadLink 后组装；第 4 项消费）。
 *
 * 字段与 `docs/公共接口契约与工程结构.md §1.3` 保持一致：
 * - [links]：主源 + 备用源；C2 多源分片时按顺序作为分片源；
 * - [audioOnly]：单文件抽 `.m4a`；
 * - [dashTracks]：B 站分轨，合轨/仅音频/仅视频/分别保存由第 4 项决定；
 * - [motionUrl]：微博/抖音 Live Photo 动图视频地址；
 * - [detailedNamingContext]：详细命名；
 * - [saveDir]：任务专属保存目录（空则用全局下载目录）。
 */
data class DownloadRequest(
    val links: List<DirectDownloadLink>,
    val platform: String = "",
    val fileNameOverride: String? = null,
    val audioOnly: Boolean = false,
    val dashTracks: DashTracks? = null,
    val motionUrl: String? = null,
    val detailedNamingContext: VideoNamingContext? = null,
    val saveDir: String? = null,
)
