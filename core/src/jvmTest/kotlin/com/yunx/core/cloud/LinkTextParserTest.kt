// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 回归用例
// 深链接/打开方式/系统分享/选中文本：10 平台域名映射与按平台开关。
package com.yunx.core.cloud

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinkTextParserTest {
    @Test fun `从深链接系统分享与选中文本提取网址`() {
        assertEquals("https://pan.quark.cn/s/abc", LinkTextParser.extract("看看这个 https://pan.quark.cn/s/abc 谢谢"))
        assertEquals("https://pan.baidu.com/s/1abc", LinkTextParser.extract(null, "链接：https://pan.baidu.com/s/1abc 提取码 abcd"))
        assertNull(LinkTextParser.extract(null, "没有链接"))
        assertNull(LinkTextParser.extract("ftp://pan.quark.cn/s/x"))
    }

    @Test fun `十平台域名映射且不抢未知链接`() {
        val cases = mapOf(
            "https://pan.quark.cn/s/a" to CloudPlatform.QUARK,
            "https://drive.uc.cn/s/a" to CloudPlatform.UC,
            "https://pan.xunlei.com/s/a" to CloudPlatform.XUNLEI,
            "https://pan.baidu.com/s/a" to CloudPlatform.BAIDU,
            "https://yun.139.com/shareweb/a" to CloudPlatform.C139,
            "https://www.123pan.com/s/a" to CloudPlatform.PAN123,
            "https://115cdn.com/s/a" to CloudPlatform.PAN115,
            "https://www.guangya.top/s/a" to CloudPlatform.GUANGYA,
            "https://wwx.lanzouy.com/abc" to CloudPlatform.LANZOU,
            "https://www.ilanzou.com/s/a" to CloudPlatform.ILANZOU,
        )
        cases.forEach { (url, platform) -> assertEquals(platform, LinkTextParser.platformOf(url), url) }
        assertNull(LinkTextParser.platformOf("https://example.com/x"))
    }

    @Test fun `按平台开关交给浏览器`() {
        val text = "分享 https://pan.quark.cn/s/abc"
        assertEquals(CloudPlatform.QUARK to "https://pan.quark.cn/s/abc", LinkTextParser.handle(listOf(text)))
        assertNull(LinkTextParser.handle(listOf(text)) { false })
        assertNull(LinkTextParser.handle(listOf("https://example.com/x")))
        assertNull(LinkTextParser.handle(emptyList()))
    }
}
