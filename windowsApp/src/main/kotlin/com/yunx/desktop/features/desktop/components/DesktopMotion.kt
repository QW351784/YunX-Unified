// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：桌面动效轻量替代。
// 原组件依赖 AI-5 主题域的 Motion/MotionPolicy（ui/theme）；按目录归属不跨包依赖，
// 这里提供同形默认实现，合并时 MainAgent 可把 reducedMotion/duration 绑到 AI-5 主题设置。
package com.yunx.desktop.features.desktop.components

/** 动效时长策略（默认原速；AI-5 主题域可按「减少动效」设置缩放） */
object DesktopMotion {
    /** 时长缩放因子（1.0 = 原速；0 = 关闭动效） */
    @Volatile
    var scale: Float = 1f

    fun duration(millis: Int): Int = (millis * scale).toInt().coerceAtLeast(0)
}

/** 减少动效开关（对应设置键 reduceMotion，由 AI-5 主题页写入后绑定） */
object DesktopMotionPolicy {
    @Volatile
    var reducedMotion: Boolean = false
}
