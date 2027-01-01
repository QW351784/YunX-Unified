// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：GitHub Token 存储单测（加密往返 / 未绑定加密器拒写 / 解密失败不删密文 / 清除）。
package com.yunx.core.github

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubTokenStoreTest {

    /** 可逆假加密器（仅测试用；生产必须是 DPAPI/AES-GCM） */
    private class FakeCipher : GitHubRuntime.TokenCipher {
        override fun encrypt(plaintext: String, purpose: String): String = "fake:$purpose:$plaintext"
        override fun decrypt(stored: String, purpose: String): String {
            require(stored.startsWith("fake:$purpose:")) { "bad cipher text" }
            return stored.removePrefix("fake:$purpose:")
        }
        override fun isEncrypted(stored: String): Boolean = stored.startsWith("fake:")
    }

    private class MemStorage : GitHubRuntime.TokenStorage {
        val map = HashMap<String, String>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private lateinit var storage: MemStorage

    @Before
    fun setUp() {
        storage = MemStorage()
        GitHubRuntime.tokenStorage = storage
        GitHubRuntime.tokenCipher = FakeCipher()
    }

    @After
    fun tearDown() {
        GitHubRuntime.tokenCipher = null
        GitHubRuntime.tokenStorage = MemStorage()
    }

    @Test
    fun roundTrip() {
        assertTrue(GitHubTokenStore.setToken("ghp_test_token_123"))
        assertEquals("ghp_test_token_123", GitHubTokenStore.getToken())
        assertTrue(GitHubTokenStore.hasToken())
        // 落盘必须是密文
        assertTrue(storage.map.values.single().startsWith("fake:github_token:"))
    }

    @Test
    fun refusesWriteWithoutCipher() {
        GitHubRuntime.tokenCipher = null
        assertFalse(GitHubTokenStore.setToken("ghp_plain"))
        assertTrue(storage.map.isEmpty())
    }

    @Test
    fun undecryptableStoredValueIsKeptNotDeleted() {
        storage.map["github_token_encrypted"] = "yunx:v1:broken:payload"
        assertNull(GitHubTokenStore.getToken())
        // 密文仍在（密钥暂时不可用不能删，对齐上游 #179）
        assertEquals("yunx:v1:broken:payload", storage.map["github_token_encrypted"])
    }

    @Test
    fun clearToken() {
        GitHubRuntime.tokenStorage.put("github_token_encrypted", "fake:github_token:x")
        assertTrue(GitHubTokenStore.setToken(null))
        assertNull(GitHubTokenStore.getToken())
        assertFalse(GitHubTokenStore.hasToken())
    }
}
