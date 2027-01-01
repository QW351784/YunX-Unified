// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// 来源：references/YunX-Desktop data/network/video/VideoModels.kt 的 VideoMedia（04bdd5c）。
// AI-2 接缝：预览域不依赖 AI-1 的解析模型（VideoMedia 归 AI-1），这里定义中性的预览媒体模型，
//           字段与 VideoMedia 一一对应；合并时 AI-1 结果页用一行映射接入（见 PreviewService）。
package com.yunx.desktop.features.desktop.preview

/** 媒体类型：视频（mp4/flv/m3u8）、图片（图集/九宫格）、音频（单文件） */
enum class PreviewMediaKind { VIDEO, IMAGE, AUDIO }

/**
 * 一条可预览的媒体（中性模型，与解析域解耦）。
 *
 * 各平台直链往往要求特定 Referer/User-Agent/Cookie 才不返回 403，
 * 所以请求头跟随媒体一起传入；**凭证头只进播放器/下载器，不写日志**。
 */
data class PreviewMedia(
    val url: String,
    val kind: PreviewMediaKind,
    val fileName: String = "",
    val size: Long = -1L,
    /** m3u8 流：走 HLS 预览路径（AcFun） */
    val isHls: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    /** 清晰度/规格标签，仅用于界面展示（如 `720P`、`原图`） */
    val quality: String = "",
    /** 分轨音轨地址（哔哩哔哩 DASH）；非空且无 previewUrl 时不做单路预览 */
    val audioUrl: String = "",
    val audioHeaders: Map<String, String> = emptyMap(),
    /** Live Photo 动图资源直链（预览侧暂不消费，下载合成归 AI-4） */
    val motionUrl: String = "",
    /** 在线预览专用直链（B 站 DASH 的合好 mp4）；空 = 用 url 本身预览 */
    val previewUrl: String = ""
)
