// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：百度登录 Cookie 规则单测（清洗稳定性 / Pan 域 STOKEN 优先 / 完整登录态判定）。
package com.yunx.desktop.features.desktop.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BaiduCookieRulesTest {

    @Test
    fun sanitizeDedupsSortsAndDropsJunk() {
        val a = BaiduCookieRules.sanitizeCookie("STOKEN=s1; BDUSS=b1; undefined; STOKEN=s2; bad=; x=null")
        // 同名取首次出现；按名排序；裸值/空值/null 丢弃
        assertEquals("BDUSS=b1; STOKEN=s1", a)
        // 同一组 Cookie 两次采样结果完全一致（稳定性检测的前提）
        assertEquals(a, BaiduCookieRules.sanitizeCookie("BDUSS=b1; STOKEN=s1"))
    }

    @Test
    fun sanitizeAcceptsCookieHeaderLine() {
        assertEquals("BDUSS=b1", BaiduCookieRules.sanitizeCookie("Cookie: BDUSS=b1"))
    }

    @Test
    fun extractRequiresPanStokenBeforeMergingRoot() {
        // Pan 域没有 STOKEN：不拿根域同名字段补齐
        val onlyPan = BaiduCookieRules.extractCookies { url ->
            if (url.contains("pan.")) "BDUSS=b1" else "STOKEN=root-token"
        }
        assertEquals("BDUSS=b1", onlyPan)

        // Pan 域有 STOKEN：合并根域
        val merged = BaiduCookieRules.extractCookies { url ->
            if (url.contains("pan.")) "BDUSS=b1; STOKEN=pan-token" else "BDUSS=b1; STOKEN=root-token; other=x"
        }
        assertTrue(merged.contains("STOKEN=pan-token"))
        assertFalse(merged.contains("root-token"))
        assertTrue(merged.contains("other=x"))
    }

    @Test
    fun completeLoginRequiresBdussAndStoken() {
        assertTrue(BaiduCookieRules.isCompleteLoginCookie("BDUSS=b1; STOKEN=s1"))
        assertFalse(BaiduCookieRules.isCompleteLoginCookie("BDUSS=b1"))
        assertFalse(BaiduCookieRules.isCompleteLoginCookie("STOKEN=s1"))
        assertFalse(BaiduCookieRules.isCompleteLoginCookie(null))
    }
}
