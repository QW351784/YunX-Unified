/*
 * YunX (云析) - Unified shared core, stream 1 tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.parse

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.InMemoryAccountStore
import com.yunx.core.history.InMemoryHistoryStore
import com.yunx.core.history.InMemoryBookmarkStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreClientTest {

    @Test fun directLinkResolvesWithoutNetworkOrHistory() = runBlocking {
        val history = InMemoryHistoryStore()
        val client = YunXCoreClient(InMemoryAccountStore(), history, InMemoryBookmarkStore())
        val r = client.resolve("https://cdn.example.com/files/report%20final.pdf?token=x")
        assertTrue("got $r", r is InputResolution.Direct)
        val d = r as InputResolution.Direct
        assertEquals("report final.pdf", d.link.fileName)
        assertEquals("cdn.example.com", d.link.platform)
        assertEquals("http", d.link.sourceKind)
        assertTrue(d.link.url.contains("%20"))
        assertTrue(history.all().isEmpty())
    }

    @Test fun unrecognizedAndLongTextReturnUnsupported() = runBlocking {
        val client = YunXCoreClient()
        val r = client.resolve("hello world ".repeat(20))
        assertTrue("got $r", r is InputResolution.Unsupported)
        assertTrue(client.resolve("   ").let { it is InputResolution.Unsupported })
    }

    @Test fun clientUsesInjectedAccountStoreForServices() {
        val store = InMemoryAccountStore()
        store.upsert(AccountRecord("video:BILIBILI", "video:BILIBILI", "B站", credentials = mapOf("cookie" to "SESSDATA=x")))
        val client = YunXCoreClient(store)
        assertNotNull(client.videoService)
        assertEquals("video:BILIBILI", store.primary(AccountRecord.videoPlatform(VideoSite.BILIBILI.name))!!.id)
    }
}
