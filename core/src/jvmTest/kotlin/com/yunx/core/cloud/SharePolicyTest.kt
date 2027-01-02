// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 回归用例
// 创建分享有效期档位 + 四种提取码规则 + 转存不支持原因。
package com.yunx.core.cloud

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharePolicyTest {
    private val oneFile = listOf(CloudFileEntry("f1", "a.mp4", size = 10))

    private fun req(
        platform: CloudPlatform, withPassword: Boolean = false, passcode: String = "", expireType: Int = 1,
    ) = ShareCreateRequest(oneFile, "分享标题", withPassword, passcode, expireType)

    @Test fun `可选提取码模式可不带码也可带四位码`() {
        assertNull(SharePolicy.plan(CloudPlatform.QUARK, req(CloudPlatform.QUARK)).passcode)
        assertTrue(SharePolicy.plan(CloudPlatform.QUARK, req(CloudPlatform.QUARK)).valid)
        val withCode = SharePolicy.plan(CloudPlatform.QUARK, req(CloudPlatform.QUARK, true, "a1b2"))
        assertEquals("a1b2", withCode.passcode)
        assertTrue(withCode.withPassword)
        assertFalse(SharePolicy.plan(CloudPlatform.QUARK, req(CloudPlatform.QUARK, true, "12")).valid)
    }

    @Test fun `百度必填四位提取码`() {
        assertFalse(SharePolicy.plan(CloudPlatform.BAIDU, req(CloudPlatform.BAIDU)).valid)
        val ok = SharePolicy.plan(CloudPlatform.BAIDU, req(CloudPlatform.BAIDU, true, "abcd", 3))
        assertTrue(ok.valid)
        assertEquals("abcd", ok.passcode)
        assertEquals(3, ok.expireType)
        assertTrue(ok.hint.contains("必须"))
    }

    @Test fun `迅雷必填但留空由服务端自动生成`() {
        val auto = SharePolicy.plan(CloudPlatform.XUNLEI, req(CloudPlatform.XUNLEI, true, ""))
        assertTrue(auto.valid)
        assertNull(auto.passcode)
        assertEquals("留空由服务端自动生成提取码", auto.hint)
        assertEquals("wxyz", SharePolicy.plan(CloudPlatform.XUNLEI, req(CloudPlatform.XUNLEI, true, "wxyz")).passcode)
    }

    @Test fun `115 与 139 服务端生成提取码且不展示输入框`() {
        listOf(CloudPlatform.PAN115, CloudPlatform.C139).forEach {
            val plan = SharePolicy.plan(it, req(it, expireType = if (it == CloudPlatform.PAN115) 101 else 1))
            assertTrue(plan.valid, it.key)
            assertNull(plan.passcode)
            assertFalse(plan.showPasscodeInput)
            assertFalse(SharePolicy.showPasscodeInput(it))
        }
    }

    @Test fun `有效期档位按平台能力校验且 115 用 101 到 105`() {
        assertTrue(SharePolicy.plan(CloudPlatform.QUARK, req(CloudPlatform.QUARK, expireType = 99)).reason!!.contains("有效期档位"))
        assertEquals(listOf(1, 2, 3, 4), SharePolicy.expireOptions(CloudPlatform.QUARK).map { it.value })
        assertEquals(listOf(101, 102, 103, 104, 105), SharePolicy.expireOptions(CloudPlatform.PAN115).map { it.value })
        assertTrue(SharePolicy.plan(CloudPlatform.PAN115, req(CloudPlatform.PAN115, expireType = 105)).valid)
        assertFalse(SharePolicy.plan(CloudPlatform.PAN115, req(CloudPlatform.PAN115, expireType = 1)).valid)
    }

    @Test fun `不支持创建分享与空选择给出原因`() {
        assertFalse(SharePolicy.plan(CloudPlatform.ILANZOU, req(CloudPlatform.ILANZOU)).valid)
        assertTrue(SharePolicy.plan(CloudPlatform.QUARK, ShareCreateRequest(emptyList())).reason!!.contains("选择"))
    }

    @Test fun `转存守卫对蓝奏云给出先下载再上传原因`() {
        val cell = SharePolicy.saveGuard(CloudPlatform.LANZOU)
        assertFalse(cell.supported)
        assertEquals(LANZOU_SHARE_SAVE_REASON, cell.reason)
        assertTrue(SharePolicy.saveGuard(CloudPlatform.QUARK).supported)
    }
}
