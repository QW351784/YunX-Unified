/*
 * YunX (云析) - Unified shared core, stream 1 tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.auth

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.InMemoryAccountStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthBackupTest {

    private fun sampleStore(): InMemoryAccountStore {
        val store = InMemoryAccountStore()
        store.upsert(AccountRecord("quark", "quark", "夸克", isPrimary = true, credentials = mapOf("cookie" to "q=1")))
        store.upsert(AccountRecord("uc", "uc", "UC", isPrimary = true, credentials = mapOf("cookie" to "u=2")))
        store.upsert(AccountRecord("baidu", "baidu", "百度", isPrimary = true, credentials = mapOf("cookie" to "b=3")))
        store.upsert(AccountRecord("pan115", "pan115", "115", isPrimary = true, credentials = mapOf("cookie" to "p=4")))
        store.upsert(AccountRecord("lanzou", "lanzou", "蓝奏", isPrimary = true, credentials = mapOf("cookie" to "l=5")))
        store.upsert(AccountRecord("c139", "c139", "移动", isPrimary = true, credentials = mapOf("cookie" to "c=6", "authorization" to "Bearer a")))
        store.upsert(AccountRecord("xunlei", "xunlei", "迅雷", isPrimary = true, credentials = mapOf("accessToken" to "x=7", "refreshToken" to "r", "deviceId" to "d")))
        store.upsert(AccountRecord("pan123", "pan123", "123", isPrimary = true, credentials = mapOf("accessToken" to "1=8", "account" to "13800000000")))
        store.upsert(AccountRecord("guangya", "guangya", "光鸭", isPrimary = true, credentials = mapOf("accessToken" to "g=9", "refreshToken" to "gr", "deviceId" to "gd", "deviceSign" to "gs")))
        store.upsert(AccountRecord("ilanzou", "ilanzou", "爱蓝奏", isPrimary = true, credentials = mapOf("appToken" to "i=10", "uuid" to "iu", "account" to "acc", "password" to "pw", "userId" to "uid")))
        store.upsert(AccountRecord("video:BILIBILI", "video:BILIBILI", "B站", isPrimary = true, credentials = mapOf("cookie" to "SESSDATA=1")))
        store.upsert(AccountRecord("video:DOUYIN", "video:DOUYIN", "抖音", isPrimary = true, credentials = mapOf("cookie" to "tt=1")))
        return store
    }

    @Test fun plainExportImportRoundTripCoversPlatforms() {
        val json = AuthBackupService.exportJson(sampleStore(), githubToken = "ghp_test")
        val root = JSONObject(json)
        assertEquals("yunx_auth_backup", root.getString("app"))
        assertEquals(1, root.getInt("version"))
        assertEquals("ghp_test", root.getString("githubToken"))
        assertEquals(12, root.getJSONArray("accounts").length())

        val target = InMemoryAccountStore()
        val result = AuthBackupService.import(target, json)
        assertEquals(12, result.restoredCount)
        assertEquals("ghp_test", result.githubToken)
        assertEquals("q=1", target.get("quark")!!.cookie)
        assertEquals("1=8", target.get("pan123")!!.accessToken)
        assertEquals("i=10", target.get("ilanzou")!!.appToken)
        assertEquals("SESSDATA=1", target.get("video:BILIBILI")!!.cookie)
        assertEquals("tt=1", target.get("video:DOUYIN")!!.cookie)
        assertEquals("Bearer a", target.get("c139")!!.credentials["authorization"])
    }

    @Test fun encryptedExportNeedsCorrectPassword() {
        val cipher = AuthBackupService.exportEncrypted(sampleStore(), "correct horse battery")
        assertTrue(AuthBackupService.isEncrypted(cipher))
        assertFalse(AuthBackupService.isEncrypted("{plain"))
        val target = InMemoryAccountStore()
        val r = AuthBackupService.import(target, cipher, "correct horse battery")
        assertEquals(12, r.restoredCount)

        var failed = false
        try {
            AuthBackupService.import(InMemoryAccountStore(), cipher, "wrong password")
        } catch (e: Exception) {
            failed = true
        }
        assertTrue("wrong password should be rejected", failed)

        var emptyPw = false
        try {
            AuthBackupService.exportEncrypted(sampleStore(), "")
        } catch (e: IllegalArgumentException) {
            emptyPw = true
        }
        assertTrue("encrypted export must reject empty password", emptyPw)
    }

    @Test fun importsOldAndroidBackupFixture() {
        // 旧版 Android Format导出器的真实字段形态：单账号平台 + 视频前缀 + 缺省字段
        val old = """
        {"app":"yunx_auth_backup","version":1,"exportedAt":1700000000000,
         "accounts":[
           {"platform":"quark","nickname":"旧夸克","cookie":"old_q","updatedAt":1700000000000},
           {"platform":"xunlei","nickname":"旧迅雷","accessToken":"old_x","refreshToken":"r","deviceId":"d"},
           {"platform":"video:BILIBILI","id":"video:BILIBILI","nickname":"旧B站","cookie":"SESS=old","isPrimary":true,"remark":""},
           {"platform":"pan123","nickname":"旧123","accessToken":"old_1","account":"138"}
         ]}
        """.trimIndent()
        val store = InMemoryAccountStore()
        val r = AuthBackupService.import(store, old)
        assertEquals(4, r.restoredCount)
        assertNull(r.githubToken)
        assertEquals("旧夸克", store.get("quark")!!.nickname)
        assertTrue(store.get("quark")!!.isPrimary)
        assertEquals("old_x", store.get("xunlei")!!.accessToken)
        assertEquals("SESS=old", store.get("video:BILIBILI")!!.cookie)
        assertEquals("138", store.get("pan123")!!.accountName)
    }

    @Test fun rejectsWrongAppAndMalformedJson() {
        var bad = false
        try { AuthBackupService.importJson(InMemoryAccountStore(), "{\"app\":\"other\"}") } catch (e: IllegalArgumentException) { bad = true }
        assertTrue(bad)
        bad = false
        try { AuthBackupService.importJson(InMemoryAccountStore(), "not json") } catch (e: IllegalArgumentException) { bad = true }
        assertTrue(bad)
        assertFalse(AuthBackupService.isEncrypted("not-base64!!"))
    }

    @Test fun onlyLoggedInFiltersEmptyAccounts() {
        val store = InMemoryAccountStore()
        store.upsert(AccountRecord("quark", "quark"))
        store.upsert(AccountRecord("uc", "uc", credentials = mapOf("cookie" to "u=1")))
        assertEquals(1, JSONObject(AuthBackupService.exportJson(store, onlyLoggedIn = true)).getJSONArray("accounts").length())
        assertEquals(2, JSONObject(AuthBackupService.exportJson(store, onlyLoggedIn = false)).getJSONArray("accounts").length())
    }
}
