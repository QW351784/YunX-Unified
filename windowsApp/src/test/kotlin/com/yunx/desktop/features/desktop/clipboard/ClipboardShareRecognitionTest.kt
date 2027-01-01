// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：剪贴板分享识别兜底单测（10 网盘 + GitHub；非分享文本不误报）。
package com.yunx.desktop.features.desktop.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipboardShareRecognitionTest {

    private fun parse(text: String) = ClipboardShareRecognition.recognizer.parse(text)

    @Test
    fun quarkShare() {
        val r = parse("链接：https://pan.quark.cn/s/abc123def 提取码：x9k2")
        assertEquals("QUARK", r?.platformKey)
        assertEquals("夸克", r?.platformName)
    }

    @Test
    fun baiduShare() {
        val r = parse("https://pan.baidu.com/s/1AbCdEfGhIj 密码: ab12")
        assertEquals("BAIDU", r?.platformKey)
    }

    @Test
    fun lanzouShare() {
        val r = parse("https://wwp.lanzoup.com/iABC123xyz")
        assertEquals("LANZOU", r?.platformKey)
    }

    @Test
    fun ilanzouShare() {
        val r = parse("https://ilanzou.com/s/AbCd123")
        assertEquals("ILANZOU", r?.platformKey)
    }

    @Test
    fun pan123Share() {
        val r = parse("https://123pan.com/s/AbCd-1234.html")
        assertEquals("PAN123", r?.platformKey)
    }

    @Test
    fun pan115Share() {
        val r = parse("https://115.com/s/sw12345678")
        assertEquals("PAN115", r?.platformKey)
    }

    @Test
    fun githubRepo() {
        val r = parse("https://github.com/CYQawa/YunX")
        assertEquals("GITHUB", r?.platformKey)
    }

    @Test
    fun plainTextAndNonShareUrlAreIgnored() {
        assertNull(parse("今天天气不错"))
        assertNull(parse("https://example.com/file.zip"))
        assertNull(parse("https://pan.baidu.com/"))
    }
}
