// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 回归用例
// 分块规划 / 续传检查点 / 源指纹 / 10 平台签名风格分派。
package com.yunx.core.upload

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UploadPlanTest {
    private val source = BytesUploadSource("file:///a.bin", "a.bin", ByteArray(20 * 1024 * 1024) { (it % 251).toByte() })

    @Test fun `小文件走单请求大文件按 8MB 切块`() {
        val single = UploadPlan.chunk(1024)
        assertEquals(1, single.parts.size)
        assertFalse(single.multipart)
        assertEquals(1024L, single.totalBytes)
        val plan = UploadPlan.chunk(20L * 1024 * 1024)
        assertEquals(3, plan.parts.size)
        assertTrue(plan.multipart)
        assertEquals(20L * 1024 * 1024, plan.totalBytes)
        assertEquals(listOf(0L, 8L * 1024 * 1024, 16L * 1024 * 1024), plan.parts.map { it.start })
        assertEquals(4L * 1024 * 1024, plan.parts.last().length)
        assertEquals(8L * 1024 * 1024, UploadPlan.MIN_PART_SIZE)
    }

    @Test fun `小于 8MB 的 partSize 自动抬到最小分块`() {
        val plan = UploadPlan.chunk(20L * 1024 * 1024, 1024)
        assertEquals(UploadPlan.MIN_PART_SIZE, plan.partSize)
        assertEquals(3, plan.parts.size)
        assertFailsWith<IllegalArgumentException> { UploadPlan.chunk(-1) }
        assertFailsWith<IllegalArgumentException> { UploadPlan.chunk(10, 0) }
    }

    @Test fun `分块上限与最小 partSize 自动调档`() {
        val huge = UploadPlan.OSS_MAX_PARTS.toLong() * UploadPlan.DEFAULT_PART_SIZE + 1
        assertFailsWith<IllegalArgumentException> { UploadPlan.chunk(huge) }
        val p = UploadPlan.minimumPartSize(huge)
        assertTrue(p >= UploadPlan.DEFAULT_PART_SIZE)
        assertTrue(UploadPlan.chunk(huge, p).parts.size <= UploadPlan.OSS_MAX_PARTS)
    }

    @Test fun `续传检查点跳过已完成分块且源文件变化不复用`() {
        val plan = UploadPlan.chunk(20L * 1024 * 1024)
        val state = UploadResumeState("upload-1", listOf(plan.parts[0].copy(etag = "e1")), UploadPlan.fingerprint(source))
        assertEquals(2, state.pending(plan).size)
        assertFalse(state.isComplete(plan))
        val completed = plan.parts.fold(state) { s, part -> s.withPart(part.copy(etag = "e${part.number}")) }
        assertTrue(completed.isComplete(plan))
        assertEquals(listOf("e1", "e2", "e3"), completed.completed.map { it.etag })
        assertTrue(UploadPlan.canResume(state, source))
        assertFalse(UploadPlan.canResume(state, BytesUploadSource("file:///b.bin", "b.bin", ByteArray(1))))
        assertFalse(UploadPlan.canResume(UploadResumeState("", sourceFingerprint = UploadPlan.fingerprint(source)), source))
        assertEquals("a.bin:20971520:application/octet-stream", UploadPlan.fingerprint(source))
    }

    @Test fun `区间校验与来源按区间读`() {
        UploadPlan.checkRange(source, 0, source.size)
        assertFailsWith<IllegalArgumentException> { UploadPlan.checkRange(source, 0, source.size + 1) }
        val src = BytesUploadSource("mem", "x", byteArrayOf(1, 2, 3, 4))
        assertEquals(listOf<Byte>(2, 3), src.readRange(1, 2).toList())
        assertFailsWith<IllegalArgumentException> { src.readRange(3, 3) }
    }

    @Test fun `十平台签名风格齐备且默认回落`() {
        assertEquals(10, UploadSigningStyles.ALL_PLATFORMS.size)
        assertEquals(UploadSigningStyle.OSS_V1, UploadSigningStyles.of("quark"))
        assertEquals(UploadSigningStyle.OSS_V1, UploadSigningStyles.of("guangya"))
        assertEquals(UploadSigningStyle.S3_V4, UploadSigningStyles.of("pan115"))
        assertEquals(UploadSigningStyle.BAIDU_RAPID, UploadSigningStyles.of("baidu"))
        assertEquals(UploadSigningStyle.C139, UploadSigningStyles.of("c139"))
        assertEquals(UploadSigningStyle.LANZOU_FORM, UploadSigningStyles.of("ilanzou"))
        assertEquals(UploadSigningStyle.XUNLEI_GCID, UploadSigningStyles.of("xunlei"))
        assertEquals(UploadSigningStyle.OSS_V1, UploadSigningStyles.of("unknown"))
    }
}
