// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 回归用例
// 10 平台 × 11 项能力矩阵：逐字对齐 Flutter DriveProvider getter，不支持项必须带原因。
package com.yunx.core.cloud

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CloudCapabilitiesTest {

    @Test fun `十平台齐备且与契约 platform key 一致`() {
        assertEquals(10, CloudPlatform.ALL.size)
        assertEquals(10, CloudCapabilities.platforms().size)
        assertEquals(
            listOf("quark", "uc", "xunlei", "baidu", "c139", "pan123", "pan115", "guangya", "lanzou", "ilanzou"),
            CloudCapabilities.all().map { it.platform.key },
        )
        assertEquals(CloudPlatform.BAIDU, CloudPlatform.fromKey("BAIDU"))
    }

    @Test fun `逐平台能力值与 Flutter provider getter 一致`() {
        // guestDownload / shareCreate / shareSave / passcodeMode / rootFid
        val expected = mapOf(
            CloudPlatform.QUARK to listOf("true", "true", "true", "OPTIONAL", "0"),
            CloudPlatform.UC to listOf("true", "true", "true", "OPTIONAL", "0"),
            CloudPlatform.XUNLEI to listOf("false", "true", "true", "REQUIRED_OR_AUTO", ""),
            CloudPlatform.BAIDU to listOf("false", "true", "true", "REQUIRED", "/"),
            CloudPlatform.C139 to listOf("false", "true", "true", "SERVER_GENERATED", "/"),
            CloudPlatform.PAN123 to listOf("false", "true", "true", "OPTIONAL", "0"),
            CloudPlatform.PAN115 to listOf("true", "true", "true", "SERVER_GENERATED", "0"),
            CloudPlatform.GUANGYA to listOf("true", "true", "true", "OPTIONAL", ""),
            CloudPlatform.LANZOU to listOf("true", "true", "false", "OPTIONAL", "-1"),
            CloudPlatform.ILANZOU to listOf("true", "false", "true", "OPTIONAL", "0"),
        )
        expected.forEach { (platform, values) ->
            val s = CloudCapabilities.of(platform)
            assertEquals(values, listOf(s.guestDownload.toString(), s.shareCreate.toString(), s.shareSave.toString(), s.passcodeMode.name, s.rootFid), platform.key)
        }
    }

    @Test fun `十平台全部支持个人网盘与上传`() {
        CloudPlatform.ALL.forEach {
            assertTrue(CloudCapabilities.supports(it, CloudCapability.CLOUD), it.key)
            assertTrue(CloudCapabilities.supports(it, CloudCapability.UPLOAD), it.key)
            assertTrue(CloudCapabilities.supportsAction(it, CloudAction.UPLOAD), it.key)
        }
    }

    @Test fun `不支持项一律给出明确原因`() {
        assertEquals(emptyList(), CloudCapabilities.audit())
        assertEquals(LANZOU_SHARE_SAVE_REASON, CloudCapabilities.reason(CloudPlatform.LANZOU, CloudAction.SHARE_SAVE))
        assertTrue(CloudCapabilities.reason(CloudPlatform.ILANZOU, CloudAction.SHARE_CREATE)!!.contains("不支持创建分享"))
        val audit = CloudProviderRegistry().audit()
        assertTrue(audit.none { it.contains("缺少原因") }, audit.joinToString("\n"))
        assertEquals(10, audit.count { it.contains("Provider 未注册") })
    }

    @Test fun `冻结契约 CloudCapabilities 字段逐项映射`() {
        val baidu = CloudCapabilities.toFrozen(CloudPlatform.BAIDU)
        assertTrue(baidu.supportsGuestBrowse)
        assertFalse(baidu.supportsGuestDownload)
        assertTrue(baidu.supportsShareSave)
        assertEquals("/", baidu.rootFid)
        assertEquals(com.yunx.core.api.SharePasscodeMode.required, baidu.sharePasscodeMode)
        val xunlei = CloudCapabilities.toFrozen(CloudPlatform.XUNLEI)
        assertEquals(com.yunx.core.api.SharePasscodeMode.requiredOrAuto, xunlei.sharePasscodeMode)
        assertEquals("", xunlei.rootFid)
        val lanzou = CloudCapabilities.toFrozen(CloudPlatform.LANZOU)
        assertEquals(LANZOU_SHARE_SAVE_REASON, lanzou.shareSaveUnsupportedReason)
        val p115 = CloudCapabilities.toFrozen(CloudPlatform.PAN115)
        assertEquals(listOf(101, 102, 103, 104, 105), p115.shareExpireOptions.map { it.value })
        assertEquals(com.yunx.core.api.SharePasscodeMode.serverGenerated, p115.sharePasscodeMode)
    }

    @Test fun `百度进目录用 fidToken 其余用 fid 且根目录归一`() {
        val file = CloudFileEntry("f1", "目录", isDir = true, fidToken = "/我的/目录")
        assertEquals("/我的/目录", CloudCapabilities.of(CloudPlatform.BAIDU).folderId(file))
        assertEquals("f1", CloudCapabilities.of(CloudPlatform.QUARK).folderId(file))
        assertEquals("/", CloudCapabilities.of(CloudPlatform.BAIDU).normalizeDir("0"))
        assertEquals("", CloudCapabilities.of(CloudPlatform.GUANGYA).normalizeDir(null))
        assertEquals("d:123", CloudCapabilities.of(CloudPlatform.LANZOU).normalizeDir("d:123"))
    }

    @Test fun `十一项契约能力与十三项动作都可查询`() {
        assertEquals(11, CloudCapability.entries.size)
        assertEquals(13, CloudAction.entries.size)
        CloudPlatform.ALL.forEach { p ->
            CloudCapability.entries.forEach { c -> CloudCapabilities.of(p).cell(c) }
            CloudAction.entries.forEach { a -> CloudCapabilities.of(p).action(a) }
        }
        assertEquals("FID_TOKEN", CloudCapabilities.of(CloudPlatform.BAIDU).cell(CloudCapability.FOLDER_ID).detail)
    }
}
