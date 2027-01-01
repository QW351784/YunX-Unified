/*
 * YunX (云析) - Unified shared core, stream 1 tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.parse

import com.yunx.core.legacy.data.download.MediaNaming
import com.yunx.core.legacy.data.network.model.DownloadLink
import com.yunx.core.legacy.data.network.video.VideoMedia
import com.yunx.core.legacy.data.network.video.VideoMediaKind
import com.yunx.core.legacy.data.network.video.VideoParseResult
import com.yunx.core.legacy.data.network.video.VideoPlatform
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkAndParseTest {

    @Test fun detectsAllTenCloudPlatforms() {
        val cases = listOf(
            "https://pan.quark.cn/s/abc123XYZ 提取码：qwer" to CloudPlatform.QUARK,
            "https://drive.uc.cn/s/AbCd123?pwd=12ab" to CloudPlatform.UC,
            "https://pan.xunlei.com/s/VNabc_123-X?pwd=z9y8" to CloudPlatform.XUNLEI,
            "https://pan.baidu.com/s/1abcdefGHIJKL?pwd=8888" to CloudPlatform.BAIDU,
            "https://yun.139.com/shareweb/#/w/i/0a5CJ2xYz 提取码: abcd" to CloudPlatform.C139,
            "https://www.123pan.com/s/2785Vv-T4Ded?pwd=abcd" to CloudPlatform.PAN123,
            "https://115.com/s/sws8lxs36jf?password=n307" to CloudPlatform.PAN115,
            "https://www.guangyapan.com/s/abcDEF_123?pwd=qwer" to CloudPlatform.GUANGYA,
            "https://www.ilanzou.com/s/abc123" to CloudPlatform.ILANZOU,
            "https://wwx.lanzoui.com/iAbc123?pwd=1234" to CloudPlatform.LANZOU
        )
        cases.forEach { (text, platform) ->
            val d = LinkInputDetector.detect(text)
            assertTrue("expected CloudShare for $text, got $d", d is DetectedInput.CloudShare)
            assertEquals(platform, (d as DetectedInput.CloudShare).platform)
        }
        val quark = LinkInputDetector.detect(cases.first().first) as DetectedInput.CloudShare
        assertEquals("qwer", quark.pwd)
        val baidu = LinkInputDetector.detect(cases[3].first) as DetectedInput.CloudShare
        assertEquals("abcdefGHIJKL", baidu.shareId)
    }

    @Test fun detectsAllEightVideoSites() {
        val cases = listOf(
            "https://v.douyin.com/abc123/" to VideoSite.DOUYIN,
            "https://xhslink.com/a/abc" to VideoSite.XHS,
            "https://v.kuaishou.com/abc123" to VideoSite.KUAISHOU,
            "https://weibo.com/1234567890/AbCdEf" to VideoSite.WEIBO,
            "https://www.acfun.cn/v/ac12345678" to VideoSite.ACFUN,
            "https://www.bilibili.com/video/BV1xx411c7mD" to VideoSite.BILIBILI,
            "https://www.pixiv.net/artworks/12345678" to VideoSite.PIXIV,
            "https://mp.weixin.qq.com/s/AbCdEf123456" to VideoSite.WECHAT_MP
        )
        cases.forEach { (text, site) ->
            val d = LinkInputDetector.detect(text)
            assertTrue("expected Video for $text, got $d", d is DetectedInput.Video)
            assertEquals(site, (d as DetectedInput.Video).site)
        }
    }

    @Test fun detectsKoulingDirectAndUnrecognized() {
        val c139 = LinkInputDetector.detect("139 盘口令：/*abc123:/ 提取码: abcd 复制打开")
        assertTrue("got $c139", c139 is DetectedInput.C139Kouling)
        assertEquals("abc123", (c139 as DetectedInput.C139Kouling).code)
        assertEquals("abcd", c139.password)
        assertTrue(LinkInputDetector.detect("迅雷口令abc123") is DetectedInput.XunleiKouling)
        assertTrue(LinkInputDetector.detect("星海口令 123456") is DetectedInput.StarSeaCommand)
        val direct = LinkInputDetector.detect("https://cdn.example.com/video/演示%20视频.mp4?token=1")
        assertTrue("got $direct", direct is DetectedInput.DirectUrl)
        assertEquals("演示 视频.mp4", (direct as DetectedInput.DirectUrl).fileName)
        assertEquals("video/mp4", direct.mime)
        // 直链保留原始编码，不提前解码
        val encoded = LinkInputDetector.detect("https://cdn.example.com/a%20b.zip") as DetectedInput.DirectUrl
        assertTrue(encoded.url.contains("a%20b.zip"))
        assertTrue(LinkInputDetector.detect("hello world ".repeat(20)) is DetectedInput.Unrecognized)
    }

    @Test fun downloadHeadersPerPlatform() {
        val svc = ShareResolutionService()
        val link = DownloadLink(fid = "f1", filename = "a.bin", downloadUrl = "https://example.com/a", size = 1)
        val quark = svc.downloadHeaders(CloudPlatform.QUARK, "tk=abc", link)
        assertEquals("tk=abc", quark["Cookie"])
        assertEquals("https://pan.quark.cn/", quark["Referer"])
        assertTrue(quark["User-Agent"]!!.isNotBlank())

        val ucGuest = svc.downloadHeaders(CloudPlatform.UC, "", link, guestCookie = "guest-tk=1")
        assertEquals("guest-tk=1", ucGuest["Cookie"])
        assertNotNull(ucGuest["Sec-Ch-Ua"])
        val ucLogin = svc.downloadHeaders(CloudPlatform.UC, "tk=login", link)
        assertEquals("tk=login", ucLogin["Cookie"])

        val xunlei = svc.downloadHeaders(CloudPlatform.XUNLEI, "c=1", link)
        assertEquals(setOf("User-Agent"), xunlei.keys)

        val baidu = svc.downloadHeaders(CloudPlatform.BAIDU, "BDUSS=1", link)
        assertEquals("BDUSS=1", baidu["Cookie"])
        assertNotNull(baidu["User-Agent"])

        val c139 = svc.downloadHeaders(CloudPlatform.C139, "c=1", link)
        assertEquals(setOf("User-Agent"), c139.keys)

        val pan115 = svc.downloadHeaders(CloudPlatform.PAN115, "UID=1", link)
        assertEquals("UID=1", pan115["Cookie"])
        assertEquals("https://115.com/", pan115["Referer"])

        val pan123 = svc.downloadHeaders(CloudPlatform.PAN123, "c=1", link)
        assertNull(pan123["Cookie"])
        assertTrue(pan123["Referer"]!!.contains("123pan"))

        val guangya = svc.downloadHeaders(CloudPlatform.GUANGYA, "c=1", link)
        assertTrue(guangya["Referer"]!!.contains("guangyapan"))

        val ilanzou = svc.downloadHeaders(CloudPlatform.ILANZOU, "c=1", link)
        assertNotNull(ilanzou["Origin"])
        val lanzou = svc.downloadHeaders(CloudPlatform.LANZOU, "c=1", link)
        assertEquals("https://example.com/", lanzou["Referer"])
        assertNotNull(lanzou["Cookie"])
    }

    @Test fun defaultDirFidsStable() {
        val svc = ShareResolutionService()
        assertEquals("0", svc.defaultDirFid(CloudPlatform.QUARK))
        assertEquals("0", svc.defaultDirFid(CloudPlatform.UC))
        assertEquals("0", svc.defaultDirFid(CloudPlatform.XUNLEI))
        assertEquals("", svc.defaultDirFid(CloudPlatform.BAIDU))
        assertEquals("0", svc.defaultDirFid(CloudPlatform.C139))
        assertEquals("0", svc.defaultDirFid(CloudPlatform.PAN123))
        assertEquals("0", svc.defaultDirFid(CloudPlatform.PAN115))
        assertEquals("", svc.defaultDirFid(CloudPlatform.GUANGYA))
        assertEquals("", svc.defaultDirFid(CloudPlatform.ILANZOU))
        assertEquals("", svc.defaultDirFid(CloudPlatform.LANZOU))
    }

    @Test fun videoPlatformNamesAndEmptyText() = runBlocking {
        VideoSite.entries.forEach { site ->
            assertTrue(VideoParseService.platformDisplayName(site).isNotEmpty())
            assertEquals(site, VideoSite.valueOf(VideoParseService.legacyPlatform(site).name))
        }
        val svc = VideoParseService()
        val miss = svc.parseText("just some text")
        assertTrue(miss.isSuccess)
        assertNull(miss.getOrNull())
    }

    @Test fun videoOutputWritesExtendedMetadata() {
        val info = VideoMediaInfo(
            url = "https://cdn/v.mp4",
            kind = "video",
            fileName = "v.mp4",
            quality = "1080P",
            audioUrl = "https://cdn/a.m4a",
            motionUrl = "https://cdn/m.mp4",
        )
        val out = VideoParseOutput(
            site = VideoSite.BILIBILI, title = "标题", author = "UP", authorId = "42",
            cover = "https://cdn/c.jpg", url = "https://b.com/v", medias = listOf(info),
        )
        val links = out.toDownloadLinks()
        assertEquals(1, links.size)
        val l = links[0]
        assertEquals("https://cdn/v.mp4", l.url)
        assertEquals("https://cdn/a.m4a", l.metadata["video.audioUrl"])
        assertEquals("https://cdn/m.mp4", l.metadata["video.motionUrl"])
        assertEquals("1080P", l.metadata["video.quality"])
        assertEquals("video", l.metadata["video.kind"])
        assertEquals("标题", l.metadata["video.title"])
        assertEquals("UP", l.metadata["video.author"])
        assertEquals("bilibili", l.platform)
        assertEquals("video", l.sourceKind)
        assertEquals("https://cdn/c.jpg", l.previewUrl)
        assertEquals("v.mp4", l.fileName)
    }

    @Test fun detailedMediaNamingKeepsUpstreamRules() {
        val r = VideoParseResult(
            platform = VideoPlatform.BILIBILI, title = "测试:视频/标题?*\"\\ <x>|", author = "作者A", authorId = "123",
            timestampSeconds = 1700000000L,
            medias = listOf(
                VideoMedia(url = "https://cdn/x.jpg", kind = VideoMediaKind.IMAGE, fileName = "1.jpg", motionUrl = "https://cdn/x.mp4"),
                VideoMedia(url = "https://cdn/y.png", kind = VideoMediaKind.IMAGE, fileName = "2.png")
            )
        )
        val folder = MediaNaming.folderName(r)
        assertTrue(folder.startsWith("bili_作者A(@123)_"))
        val detailed = MediaNaming.detailed(r)
        val n = detailed.medias[0].fileName
        assertTrue("got=$n", n.startsWith("bili_作者A(@123)_"))
        assertTrue(n.contains("_motion_1.jpg"))
        assertTrue(n.none { it == ':' || it == '/' || it == '?' || it == '*' || it == '"' || it == '\\' || it == '<' || it == '>' || it == '|' })
        val n2 = detailed.medias[1].fileName
        assertTrue(n2.endsWith("_photo_2.png"))
        assertTrue(n != n2)
        assertFalse(MediaNaming.detailed(VideoParseResult(VideoPlatform.WEIBO, "t")).medias.isNotEmpty())
    }
}
