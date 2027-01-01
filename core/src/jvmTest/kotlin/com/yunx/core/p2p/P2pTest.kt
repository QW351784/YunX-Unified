/*
 * YunX (云析) - Unified shared core, AI-4 p2p tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.p2p

import com.yunx.core.download.DownloadSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64

class P2pTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    @Test fun magnetParseAndKind() {
        val hex = "0123456789abcdef0123456789abcdef01234567"
        val url = "magnet:?xt=urn:btih:$hex&dn=Demo%20File&tr=udp%3A%2F%2Ftracker.example.org%3A1337%2Fannounce&xl=12345"
        assertEquals("magnet", MagnetLink.kindOf(url))
        val info = MagnetLink.parse(url)
        assertNotNull(info)
        assertEquals(hex, info!!.infoHashHex)
        assertEquals("Demo File", info.displayName)
        assertEquals(12345L, info.sizeBytes)
        assertEquals(1, info.trackers.size)
        assertTrue(MagnetLink.isMagnet(url))
        assertFalse(MagnetLink.isMagnet("https://a/b"))
        assertEquals("ed2k", MagnetLink.kindOf("ed2k://|file|a.mp4|100|0123456789abcdef0123456789abcdef|/"))
        assertEquals("torrent", MagnetLink.kindOf("C:\\downloads\\a.torrent"))
        assertEquals("unknown", MagnetLink.kindOf("hello"))
    }

    @Test fun magnetBase32InfoHash() {
        val hex = "0123456789abcdef0123456789abcdef01234567"
        val raw = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val b32 = base32(raw)
        val parsed = MagnetLink.parse("magnet:?xt=urn:btih:$b32")
        assertNotNull(parsed)
        assertEquals(hex, parsed!!.infoHashHex)
    }

    private fun base32(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val sb = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                sb.append(alphabet[(buffer shr bits) and 31])
            }
        }
        if (bits > 0) sb.append(alphabet[(buffer shl (5 - bits)) and 31])
        return sb.toString()
    }

    @Test fun ed2kParse() {
        val hash = "0123456789abcdef0123456789abcdef"
        val info = MagnetLink.parseEd2k("ed2k://|file|Demo%20Video.mp4|2048|$hash|/")
        assertNotNull(info)
        assertEquals("Demo Video.mp4", info!!.fileName)
        assertEquals(2048L, info.sizeBytes)
        assertEquals(hash, info.hash)
        assertNull(MagnetLink.parseEd2k("ed2k://|file|x.mp4|abc|$hash|/"))
        assertNull(MagnetLink.parseEd2k("ed2k://|file|x.mp4|10|short|/"))
    }

    @Test fun torrentParserSingleAndMultiFile() {
        val announce = "http://tracker.example.org/announce"
        val info: Map<String, Any?> = mapOf("name" to "demo.bin", "piece length" to 262144L, "length" to 1024L, "pieces" to ByteArray(20))
        val root: Map<String, Any?> = mapOf("announce" to announce, "info" to info)
        val parser = TorrentParser
        val data = parser.encode(root)
        val meta = parser.parse(data)
        assertEquals("demo.bin", meta.name)
        assertEquals(1024L, meta.totalLength)
        assertEquals(262144L, meta.pieceLength)
        assertEquals(1, meta.files.size)
        assertEquals(listOf(announce), meta.trackers)
        val rawInfo = parser.encode(info)
        val expected = MessageDigest.getInstance("SHA-1").digest(rawInfo).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        assertEquals(expected, meta.infoHashHex)

        val multiInfo: Map<String, Any?> = mapOf(
            "name" to "album",
            "piece length" to 16384L,
            "files" to listOf(
                mapOf("length" to 10L, "path" to listOf("a.txt")),
                mapOf("length" to 20L, "path" to listOf("sub", "b.txt")),
            ),
        )
        val multi = parser.parse(parser.encode(mapOf("info" to multiInfo)))
        assertEquals(30L, multi.totalLength)
        assertEquals(listOf("a.txt", "sub/b.txt"), multi.files.map { it.path })
    }

    @Test fun trackerListValidateAddRemoveAndAugment() {
        assertTrue(TrackerList.isValid("udp://tracker.example.org:1337/announce"))
        assertTrue(TrackerList.isValid("https://tracker.example.org/announce"))
        assertFalse(TrackerList.isValid("ftp://tracker.example.org/announce"))
        assertFalse(TrackerList.isValid("udp://tracker.example.org:99999/announce"))
        assertFalse(TrackerList.isValid("not a tracker"))
        val base = TrackerList.defaults()
        assertTrue(base.isNotEmpty())
        val (added, ok) = TrackerList.add(base, "udp://tracker.example.org:1337/announce")
        assertTrue(ok)
        val (dup, ok2) = TrackerList.add(added, "udp://tracker.example.org:1337/announce")
        assertFalse(ok2)
        assertEquals(added.size, dup.size)
        val afterRemove = TrackerList.remove(added, "udp://tracker.example.org:1337/announce")
        assertFalse(afterRemove.contains("udp://tracker.example.org:1337/announce"))
        val magnet = MagnetLink.parse("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=x")!!.raw
        val augmented = TrackerList.augmentMagnet(magnet, listOf("udp://tracker.example.org:1337/announce"))
        assertTrue(augmented.contains("tr="))
    }

    @Test fun baiduSliceVerifyCrcAndMd5() {
        val data = ByteArray(1024 * 1024) { (it % 251).toByte() }
        val crc = BaiduP2pSupport.crc32(data)
        assertTrue(BaiduP2pSupport.verifySlice(data, crc.toString(), null).ok)
        assertFalse(BaiduP2pSupport.verifySlice(data, (crc + 1).toString(), null).ok)
        assertFalse(BaiduP2pSupport.verifySlice(data, "not-a-number", null).ok)
        val md5 = MessageDigest.getInstance("MD5").digest(data)
        val b64 = Base64.getEncoder().encodeToString(md5)
        assertTrue(BaiduP2pSupport.verifySlice(data, null, b64).ok)
        assertFalse(BaiduP2pSupport.verifySlice(data, null, Base64.getEncoder().encodeToString(ByteArray(16))).ok)
        assertFalse(BaiduP2pSupport.verifySlice(data, null, null).ok)
        assertEquals(BaiduP2pSupport.SLICE_SIZE, data.size)
    }

    @Test fun baiduAddressPolicyBlocksPrivateNetworks() {
        val kept = BaiduP2pSupport.filterCdnUrls(listOf(
            "http://cdn.example.com/a",
            "https://127.0.0.1/a",
            "https://localhost/a",
            "https://192.168.1.5/a",
            "https://10.0.0.1/a",
            "https://cdn.example.com/a",
        ))
        assertEquals(listOf("https://cdn.example.com/a"), kept)
        val peers = BaiduP2pSupport.filterPublicPeers(listOf("127.0.0.1:80", "192.168.1.2:6881", "8.8.8.8:6881", "1.1.1.1:0", "bad"))
        assertEquals(listOf("8.8.8.8:6881"), peers)
        assertEquals(listOf(0L to 1024L * 1024, 1024L * 1024 to 100L), BaiduP2pSupport.planSlices(1024L * 1024 + 100L))
    }

    @Test fun baiduSettingsDefaultsAreCdnPreferred() {
        val s = DownloadSettings()
        assertEquals(DownloadSettings.BAIDU_MODE_CDN_PREFER, s.baiduP2pMode)
        assertFalse(s.baiduP2pSnapshotConfirmed)
    }
}
