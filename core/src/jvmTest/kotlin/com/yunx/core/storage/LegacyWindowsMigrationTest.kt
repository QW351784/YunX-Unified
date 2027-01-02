// YunX-Unified (云析) · AGPL-3.0-or-later
// 旧 Windows 数据迁移与旧凭证解密测试：密文格式、机器包裹密钥、幂等两次启动校验。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
package com.yunx.core.storage

import com.yunx.core.storage.migrations.LegacyAccount
import com.yunx.core.storage.migrations.LegacyAccountSink
import com.yunx.core.storage.migrations.LegacyOrigin
import com.yunx.core.storage.migrations.LegacySourceSet
import com.yunx.core.storage.migrations.LegacyTableReader
import com.yunx.core.storage.migrations.LegacyMigrator
import com.yunx.core.storage.migrations.MigrationState
import com.yunx.core.storage.migrations.WindowsLegacyMigration
import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LegacyWindowsMigrationTest {
    private class RecordingSink : LegacyAccountSink {
        val accounts = mutableListOf<LegacyAccount>()
        override fun upsert(account: LegacyAccount) { accounts += account }
    }

    private class FakeReader(private val tables: Set<String>, private val data: Map<String, List<Map<String, String>>>) : LegacyTableReader {
        override fun tables(): Set<String> = tables
        override fun rows(table: String): List<Map<String, String>> = data[table].orEmpty()
        override fun close() = Unit
    }

    private fun encode(secret: ByteArray, purpose: String, plaintext: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val b64 = Base64.getEncoder()
        return "yunx:v1:${b64.encodeToString(iv)}:${b64.encodeToString(ct)}"
    }

    @Test
    fun looseKeyDecryptsLegacyCiphertextAndEncryptRoundTrips() {
        val dir = Files.createTempDirectory("yunx-legacy-key").toFile()
        try {
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            File(dir, LegacyFileCredentialCipher.KEY_FILE).writeBytes(key)
            val cipher = LegacyFileCredentialCipher(keyFileProvider = { File(dir, LegacyFileCredentialCipher.KEY_FILE) })
            val stored = encode(key, "quark.cookie", "q=1; __pus=abc")
            assertEquals("q=1; __pus=abc", cipher.decrypt("quark.cookie", stored))
            assertNull(cipher.decrypt("uc.cookie", stored), "AAD 不一致必须解不开")
            val encrypted = assertNotNull(cipher.encrypt("quark.cookie", "q=2"))
            assertTrue(encrypted.startsWith("yunx:v1:"))
            assertEquals("q=2", cipher.decrypt("quark.cookie", encrypted))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun machineWrappedKeyIsUnwrappedWithFingerprint() {
        val dir = Files.createTempDirectory("yunx-legacy-mk").toFile()
        try {
            val fingerprint = "yunx-desktop|Linux|amd64|test-guid"
            val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val spec = PBEKeySpec(fingerprint.toCharArray(), salt, 210_000, 256)
            val wrapKey = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(wrapKey, "AES"), GCMParameterSpec(128, iv))
            val wrapped = c.doFinal(secret)
            val b64 = Base64.getEncoder()
            File(dir, LegacyFileCredentialCipher.KEY_FILE).writeText(
                "yunx:key:mk:v1:${b64.encodeToString(salt)}:${b64.encodeToString(iv)}:${b64.encodeToString(wrapped)}"
            )
            val cipher = LegacyFileCredentialCipher(
                keyFileProvider = { File(dir, LegacyFileCredentialCipher.KEY_FILE) },
                machineFingerprintProvider = { fingerprint },
            )
            val stored = encode(secret, "baidu.cookie", "BDUSS=token")
            assertEquals("BDUSS=token", cipher.decrypt("baidu.cookie", stored))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun windowsMigrationImportsAccountsAndVerifiesOnSecondBoot() {
        val root = Files.createTempDirectory("yunx-win-migrate").toFile()
        try {
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            File(root, LegacyFileCredentialCipher.KEY_FILE).writeBytes(key)
            val encryptedCookie = encode(key, "quark.cookie", "q=legacy-cookie")
            val fakeDb = File(root, "yunx.db").apply { writeText("placeholder") }
            val reader = FakeReader(
                tables = setOf("quark_account", "pan123_account"),
                data = mapOf(
                    "quark_account" to listOf(mapOf("id" to "1", "cookie" to encryptedCookie, "nickname" to "旧夸克", "isPrimary" to "1")),
                    "pan123_account" to listOf(mapOf("id" to "2", "accessToken" to "tok123", "account" to "13800000000")),
                ),
            )
            val storage = InMemoryKeyValueStorage()
            val files = JvmFileAccess()
            val sink = RecordingSink()
            val migrator = LegacyMigrator(
                storage, files, object : Clock { override fun nowMillis() = 1_700_000_000_000L },
                LegacyFileCredentialCipher(keyFileProvider = { File(root, LegacyFileCredentialCipher.KEY_FILE) }),
                sink,
            )
            migrator.readerFactory = { reader }
            val source = LegacySourceSet(LegacyOrigin.WINDOWS, root.absolutePath, root.absolutePath)
            val first = migrator.runOnBoot(listOf(source))
            assertEquals(MigrationState.PENDING_FIRST_BOOT, first.origins.single().state)
            assertTrue(first.totalImported == 2)
            assertEquals("q=legacy-cookie", sink.accounts.first { it.platform == "quark" }.credential["cookie"])
            assertEquals("tok123", sink.accounts.first { it.platform == "pan123" }.credential["accessToken"])
            assertTrue(fakeDb.isFile)

            val second = migrator.runOnBoot(listOf(source))
            assertEquals(MigrationState.DONE, second.origins.single().state)
            assertTrue(second.origins.single().verified)
            assertEquals(2, sink.accounts.size, "第二次启动只校验不重复导入")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun windowsMigrationRecordsErrorWhenReaderThrows() {
        val root = Files.createTempDirectory("yunx-win-bad-db").toFile()
        try {
            File(root, "yunx.db").writeText("placeholder")
            val migration = WindowsLegacyMigration(
                InMemoryKeyValueStorage(), JvmFileAccess(),
                readerFactory = { throw IllegalStateException("not a sqlite file") },
                importer = { error("不应走到导入") },
            )
            val report = migration.migrate(LegacySourceSet(LegacyOrigin.WINDOWS, root.absolutePath, root.absolutePath))
            assertTrue(report.errors.any { it.contains("旧库读取失败") })
        } finally {
            root.deleteRecursively()
        }
    }
}
