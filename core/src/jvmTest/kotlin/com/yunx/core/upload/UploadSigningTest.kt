// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 回归用例
// 上传签名固定向量：沿用 Android 原版 UploadSigningTest.kt 的 openssl/python 独立算出的期望值。
package com.yunx.core.upload

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import java.security.MessageDigest

class UploadSigningTest {

    @Test fun `十六进制补零且小写`() {
        assertEquals("", UploadSigning.hex(ByteArray(0)))
        assertEquals("00ff10", UploadSigning.hex(byteArrayOf(0x00, 0xFF.toByte(), 0x10)))
    }

    @Test fun `标准 base64 的三种补齐`() {
        assertEquals("", UploadSigning.base64(ByteArray(0)))
        assertEquals("Zg==", UploadSigning.base64("f".toByteArray()))
        assertEquals("Zm8=", UploadSigning.base64("fo".toByteArray()))
        assertEquals("Zm9v", UploadSigning.base64("foo".toByteArray()))
        assertEquals("Zm9vYmFy", UploadSigning.base64("foobar".toByteArray()))
    }

    @Test fun `URL-safe base64 换字母表且可去填充`() {
        assertEquals("-_8=", UploadSigning.base64(byteArrayOf(0xFB.toByte(), 0xFF.toByte()), urlSafe = true))
        assertEquals("++8=", UploadSigning.base64(byteArrayOf(0xFB.toByte(), 0xEF.toByte())))
        assertEquals("-_8", UploadSigning.base64(byteArrayOf(0xFB.toByte(), 0xFF.toByte()), urlSafe = true, padding = false))
    }

    @Test fun `OSS V1 签名串与抓包格式一致`() {
        assertEquals(
            "OSS AKID:ds4+7X/EpW+x5USaSpTVsFn6uxo=",
            UploadSigning.ossV1Authorization("AKID", "secret", "PUT", "application/octet-stream", "Wed, 21 Oct 2015 07:28:00 GMT", "/bucket/object?partNumber=1&uploadId=abc"),
        )
    }

    @Test fun `OSS V1 把 security-token 计入待签串`() {
        assertEquals(
            "OSS AKID:mZEK0TqBfU5qh1a4s5UT4BQ94is=",
            UploadSigning.ossV1Authorization("AKID", "secret", "PUT", "application/octet-stream", "Wed, 21 Oct 2015 07:28:00 GMT", "/bucket/object?partNumber=1&uploadId=abc", "STS.token"),
        )
    }

    @Test fun `迅雷 gcid 先拼原始摘要再整体哈希`() {
        val blocks = listOf(sha1("abc"), sha1("def"))
        assertEquals("18A55436CE198B1412DF9FA91896524CE4173053", UploadSigning.gcid(blocks))
    }

    @Test fun `合并 XML 按顺序编号并转义 ETag`() {
        assertEquals(
            "<CompleteMultipartUpload><Part><PartNumber>1</PartNumber><ETag>&quot;a&amp;b&quot;</ETag></Part>" +
                "<Part><PartNumber>2</PartNumber><ETag>&quot;c&quot;</ETag></Part></CompleteMultipartUpload>",
            UploadSigning.completeXml(listOf("\"a&b\"", "\"c\"")),
        )
    }

    @Test fun `识别带命名空间的 S3 错误响应与 XML 实体`() {
        assertTrue(UploadSigning.xmlError("<Error><Code>NoSuchUpload</Code></Error>"))
        assertTrue(UploadSigning.xmlError("<s3:Error><Code>x</Code></s3:Error>"))
        assertFalse(UploadSigning.xmlError("<CompleteMultipartUpload/>"))
        assertEquals("abc-123", UploadSigning.xmlValue("<r><UploadId>abc-123</UploadId></r>", "UploadId"))
        assertEquals("<x>", UploadSigning.xmlValue("<r><E>&lt;x&gt;</E></r>", "E"))
        assertEquals("a&amp;b", UploadSigning.xmlEscape("a&b"))
    }

    @Test fun `SHA256 与 HMAC 口径`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", UploadSigning.sha256Hex("abc".toByteArray()))
        assertEquals("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8",
            UploadSigning.hex(UploadSigning.hmac("HmacSHA256", "key".toByteArray(), "The quick brown fox jumps over the lazy dog".toByteArray())))
    }

    private fun sha1(value: String): ByteArray = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
}
