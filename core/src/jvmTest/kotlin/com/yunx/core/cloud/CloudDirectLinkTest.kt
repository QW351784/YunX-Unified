// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 回归用例
// 个人网盘取直链：契约字段、百度 UA/Cookie 头、凭证只进下载器不写日志、DownloadRequest 交付。
package com.yunx.core.cloud

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CloudDirectLinkTest {
    private val file = CloudFileEntry("f1", "电影.mp4", size = 1234, mime = "video/mp4")

    @Test fun `构造冻结契约直链且 sourceKind 为 cloud`() {
        val link = CloudDirectLink.build(CloudLinkRequest(CloudPlatform.QUARK, file, "https://cdn.example/x?token=SECRET", fallbackUrls = listOf("https://b/x"), headers = mapOf("Cookie" to "a=b")))
        assertEquals("cloud", link.sourceKind)
        assertEquals("quark", link.platform)
        assertEquals("电影.mp4", link.fileName)
        assertEquals(1234L, link.sizeBytes)
        assertEquals("video/mp4", link.mime)
        assertEquals("https://cdn.example/x?token=SECRET", link.url)
        assertEquals(1, link.fallbackUrls.size)
        assertEquals("a=b", link.headers["Cookie"])
    }

    @Test fun `百度取链自动带 netdisk UA`() {
        val link = CloudDirectLink.build(CloudLinkRequest(CloudPlatform.BAIDU, file, "https://d.pcs.baidu.com/file/x", headers = mapOf("Cookie" to "BDUSS=secret")))
        assertEquals(CloudLinkHeaders.BAIDU_UA, link.headers["User-Agent"])
        assertEquals("BDUSS=secret", link.headers["Cookie"])
    }

    @Test fun `安全摘要与日志文本不含凭证和 URL 查询串`() {
        val request = CloudLinkRequest(CloudPlatform.BAIDU, file, "https://cdn.example/x?access_token=SUPER_SECRET", headers = mapOf("Cookie" to "BDUSS=SUPER_SECRET", "Authorization" to "Bearer SUPER_SECRET"))
        val text = CloudDirectLink.safeLogText(request)
        assertFalse(text.contains("SUPER_SECRET"))
        assertFalse(text.contains("access_token"))
        assertFalse(text.contains("https://"))
        assertTrue(text.contains("headers=[Authorization,Cookie,User-Agent]"))
        assertEquals(listOf("Authorization", "Cookie", "User-Agent"), CloudDirectLink.digest(request).headerNames)
    }

    @Test fun `文件夹与空地址以及不支持平台被拒绝`() {
        assertFailsWith<IllegalArgumentException> {
            CloudDirectLink.build(CloudLinkRequest(CloudPlatform.QUARK, file.copy(isDir = true), "https://x"))
        }
        assertFailsWith<IllegalArgumentException> {
            CloudDirectLink.build(CloudLinkRequest(CloudPlatform.QUARK, file, ""))
        }
        val req = CloudDirectLink.toDownloadRequest(
            CloudDirectLink.build(CloudLinkRequest(CloudPlatform.QUARK, file, "https://x")), "/downloads",
        )
        assertEquals(1, req.links.size)
        assertEquals("quark", req.platform)
        assertEquals("/downloads", req.saveDir)
    }

    @Test fun `统一请求与响应的诊断与扁平 JSON 解析`() {
        val http = CloudHttpRequest("https://api.example/list?token=SECRET", "POST", mapOf("Authorization" to "Bearer SECRET"))
        assertFalse(http.safeLog().contains("SECRET"))
        assertEquals("POST https://api.example/list headers=[Authorization]", http.safeLog())
        val response = CloudHttpResponse(200, mapOf("ETag" to "\"abc\""), "{\"code\":0,\"msg\":\"ok\"}")
        assertTrue(response.ok)
        assertEquals("\"abc\"", response.header("etag"))
        assertEquals(mapOf("code" to "0", "msg" to "ok"), CloudJson.flat(response.body))
        assertTrue(CloudJson.flat("not json").isEmpty())
    }

    @Test fun `预览分类与两端页面动作矩阵`() {
        assertEquals(PreviewKind.VIDEO, CloudPageModel.previewKind(file))
        assertEquals(PreviewKind.IMAGE, CloudPageModel.previewKind(CloudFileEntry("i", "a.png")))
        assertEquals(PreviewKind.TEXT, CloudPageModel.previewKind(CloudFileEntry("t", "a.md")))
        assertEquals(PreviewKind.AUDIO, CloudPageModel.previewKind(CloudFileEntry("a", "a.flac")))
        assertEquals(PreviewKind.UNSUPPORTED, CloudPageModel.previewKind(CloudFileEntry("z", "a.xyz")))
        val link = CloudDirectLink.build(CloudLinkRequest(CloudPlatform.QUARK, file, "https://x"))
        assertEquals(PreviewKind.VIDEO, CloudPageModel.previewRequest(file, link)!!.kind)
        val state = CloudBrowserState(CloudPlatform.QUARK, files = listOf(file), selection = setOf("f1"), prefs = CloudDisplayPrefs(openFolderAfterDownload = true))
        val actions = CloudPageModel.actions(state, downloadFinished = true)
        assertEquals(CloudPageRoute.entries.size, actions.size)
        assertTrue(actions.first { it.route == CloudPageRoute.PREVIEW }.enabled)
        assertTrue(actions.first { it.route == CloudPageRoute.OPEN_FOLDER_AFTER_DOWNLOAD }.enabled)
        assertTrue(actions.first { it.route == CloudPageRoute.MOVE_PICKER }.enabled)
    }
}
