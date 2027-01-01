/*
 * YunX (云析) - Unified shared core, mux stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.mux

import com.yunx.core.download.DashMergeMode
import com.yunx.core.download.DownloadPathPolicy

/**
 * B 站 DASH 合轨文件名/输出规划（纯函数）：
 * 把「合轨 / 仅音频 / 仅视频 / 分别保存」翻译成输出文件列表，供 Windows / Android 合轨器执行。
 *
 * 命名规则（与参考桌面版一致）：
 * - 合轨：`标题[_清晰度]_merged.mp4`
 * - 仅音频：`标题[_清晰度].m4a`
 * - 仅视频：`标题[_清晰度]_video.mp4`
 * - 分别保存：`标题[_清晰度]_video.mp4` + `标题[_清晰度]_audio.m4s`（音频原容器）
 */
object DashTrackPlan {

    data class Output(
        val mode: DashMergeMode,
        val videoFile: String? = null,
        val audioFile: String? = null,
        val mergedFile: String? = null,
    )

    fun requireMux(mode: DashMergeMode, hasAudio: Boolean): Boolean =
        mode == DashMergeMode.MERGE_ONLY && hasAudio

    fun stemOf(title: String, quality: String? = null, fallback: String = "video"): String {
        var stem = DownloadPathPolicy.sanitizeName(title.substringBeforeLast('.', title), fallback)
        if (stem.isBlank()) stem = fallback
        quality?.trim()?.takeIf { it.isNotEmpty() }?.let { q ->
            stem += "_" + DownloadPathPolicy.sanitizeName(q, "")
        }
        return stem
    }

    fun plan(title: String, quality: String? = null, mode: DashMergeMode, hasAudio: Boolean): Output {
        val stem = stemOf(title, quality)
        return when (mode) {
            DashMergeMode.MERGE_ONLY -> if (hasAudio) Output(
                mode = mode,
                videoFile = "${stem}_video_track.m4s",
                audioFile = "${stem}_audio_track.m4s",
                mergedFile = "${stem}_merged.mp4",
            ) else Output(mode = mode, videoFile = "${stem}_merged.mp4")
            DashMergeMode.AUDIO_ONLY -> Output(mode = mode, mergedFile = "$stem.m4a")
            DashMergeMode.VIDEO_ONLY -> Output(mode = mode, mergedFile = "${stem}_video.mp4")
            DashMergeMode.SEPARATE -> Output(
                mode = mode,
                videoFile = "${stem}_video.mp4",
                audioFile = "${stem}_audio.m4s",
            )
        }
    }
}
