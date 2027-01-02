// YunX-Unified (云析) · AGPL-3.0-or-later
// 回归：10 平台个人网盘 Provider 注册/能力审计，以及认证备份端口导出导入闭环。
package com.yunx.core.cloud

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.InMemoryAccountStore
import com.yunx.core.auth.AccountAuthBackupPort
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CloudProviderWiringTest {

    @Test fun `十个平台个人网盘 Provider 全部注册且能力审计无缺项`() {
        val registry = CloudProviderFactory.registry(InMemoryAccountStore())
        assertEquals(10, registry.wiredPlatforms().size)
        assertTrue(registry.unwiredPlatforms().isEmpty())
        assertEquals(CloudPlatform.ALL.toSet(), registry.wiredPlatforms().toSet())
        assertTrue(registry.audit().isEmpty(), "能力审计不应有缺项：${registry.audit()}")
    }

    @Test fun `未登录账号时各平台给出明确登录提示而不是网络请求`() {
        val registry = CloudProviderFactory.registry(InMemoryAccountStore())
        CloudPlatform.ALL.forEach { platform ->
            val error = assertFailsWith<CloudException> {
                registry.spec(platform).listFiles("default", CloudCapabilities.of(platform).rootFid)
            }
            assertTrue(error.message.orEmpty().contains("登录"), "${platform.key} 未登录提示缺失：${error.message}")
        }
    }

    @Test fun `显式账号 id 只认属于该平台的账号`() {
        val store = InMemoryAccountStore()
        val registry = CloudProviderFactory.registry(store)
        val error = assertFailsWith<CloudException> {
            registry.spec(CloudPlatform.QUARK).listFiles("xunlei-1", "0")
        }
        assertTrue(error.message.orEmpty().contains("登录"))
    }

    @Test fun `认证备份端口导出加密 yunx 并导入恢复账号`() {
        val source = InMemoryAccountStore()
        source.upsert(AccountRecord("quark", "quark", "夸克", isPrimary = true, credentials = mapOf("cookie" to "q=1")))
        source.upsert(AccountRecord("pan123", "pan123", "123云盘", isPrimary = true, credentials = mapOf("accessToken" to "t=2")))
        val dir = Files.createTempDirectory("yunx-auth-backup-test").toFile()
        try {
            val port = AccountAuthBackupPort(source)
            val exported = port.export("12345678", dir.absolutePath).getOrThrow()
            val file = File(exported)
            assertTrue(file.isFile)
            assertTrue(file.name.endsWith(".yunx"))
            assertTrue(file.readText().isNotBlank())

            val target = InMemoryAccountStore()
            val restored = AccountAuthBackupPort(target).import(exported, "12345678").getOrThrow()
            assertEquals(2, restored)
            assertEquals(setOf("quark", "pan123"), target.all().map { it.platform }.toSet())
            assertEquals("t=2", target.primary("pan123")?.accessToken)

            assertTrue(AccountAuthBackupPort(InMemoryAccountStore()).import(exported, "wrong-pass").isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun `认证备份口令不足八位导出失败`() {
        val result = AccountAuthBackupPort(InMemoryAccountStore()).export("123", "/tmp")
        assertTrue(result.isFailure)
    }
}
