/*
 * YunX (云析) - Unified shared core, AI-4 mux/hls tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.mux

import com.yunx.core.download.DashMergeMode
import com.yunx.core.download.DownloadOutcome
import com.yunx.core.download.HlsDownloader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.File
import java.nio.file.Files

class MuxAndMediaTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    @Test fun hlsParseMasterPicksHighestBandwidth() {
        val hls = HlsDownloader()
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e,mp4a.40.2"
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1920x1080
            https://cdn.example.com/high/index.m3u8
        """.trimIndent()
        val parsed = hls.parse(master, "https://cdn.example.com/v/master.m3u8")
        assertTrue(parsed is HlsDownloader.Playlist.Master)
        val variants = (parsed as HlsDownloader.Playlist.Master).variants
        assertEquals(2, variants.size)
        assertEquals("https://cdn.example.com/v/low/index.m3u8", variants[0].url)
        val best = hls.pickBestVariant(variants)
        assertNotNull(best)
        assertEquals(1920, hls.pickBestVariant(variants)!!.url.let { if (it.contains("high")) 1920 else 0 })
        assertNotNull(hls.pickBestVariant(variants))
    }

    @Test fun hlsParseMediaWithKeyMapAndByteRange() {
        val hls = HlsDownloader()
        val media = """
            #EXTM3U
            #EXT-X-TARGETDURATION:10
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x00000000000000000000000000000001
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="720@0"
            #EXTINF:9.9,
            #EXT-X-BYTERANGE:1024@720
            seg1.m4s
            #EXTINF:5.0,
            https://cdn.example.com/seg2.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = hls.parse(media, "https://cdn.example.com/a/index.m3u8")
        assertTrue(parsed is HlsDownloader.Playlist.Media)
        val pl = (parsed as HlsDownloader.Playlist.Media).playlist
        assertEquals(2, pl.segments.size)
        assertTrue(pl.segments[0].key!!.isAes128)
        assertEquals("https://cdn.example.com/a/key.bin", pl.segments[0].key!!.uri)
        assertEquals("https://cdn.example.com/a/init.mp4", pl.segments[0].mapUrl)
        assertEquals(1024L, pl.segments[0].byteRange!!.length)
        assertEquals(720L, pl.segments[0].byteRange!!.offset)
        assertEquals("https://cdn.example.com/seg2.m4s", pl.segments[1].url)
        assertEquals(0, pl.segments[0].sequence)
        assertEquals(1, pl.segments[1].sequence)
    }

    @Test fun hlsRejectsHttpUrl() = runBlocking {
        val out = HlsDownloader().download("http://example.com/a.m3u8", emptyMap(), File(Files.createTempDirectory("hls").toFile(), "x.ts"))
        assertTrue(out is DownloadOutcome.Failed)
    }

    @Test fun hlsAesDecryptRoundTrip() {
        val key = ByteArray(16) { it.toByte() }
        val iv = ByteArray(16) { (it + 1).toByte() }
        val plain = ByteArray(64) { (it * 3).toByte() }
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.IvParameterSpec(iv))
        val enc = cipher.doFinal(plain)
        val dec = HlsDownloader().decryptAes128(enc, key, "0102030405060708090a0b0c0d0e0f10", 5)
        assertTrue(plain.contentEquals(dec))
    }

    @Test fun dashTrackPlanAllModes() {
        val merged = DashTrackPlan.plan("标题.mp4", "1080P", DashMergeMode.MERGE_ONLY, hasAudio = true)
        assertEquals("标题_1080P_video_track.m4s", merged.videoFile)
        assertEquals("标题_1080P_audio_track.m4s", merged.audioFile)
        assertEquals("标题_1080P_merged.mp4", merged.mergedFile)
        val single = DashTrackPlan.plan("标题", null, DashMergeMode.MERGE_ONLY, hasAudio = false)
        assertNull(single.mergedFile)
        assertEquals("标题_merged.mp4", single.videoFile)
        assertEquals("标题.m4a", DashTrackPlan.plan("标题", null, DashMergeMode.AUDIO_ONLY, true).mergedFile)
        assertEquals("标题_video.mp4", DashTrackPlan.plan("标题", null, DashMergeMode.VIDEO_ONLY, true).mergedFile)
        val sep = DashTrackPlan.plan("标题", "4K", DashMergeMode.SEPARATE, true)
        assertEquals("标题_4K_video.mp4", sep.videoFile)
        assertEquals("标题_4K_audio.m4s", sep.audioFile)
        assertTrue(DashTrackPlan.requireMux(DashMergeMode.MERGE_ONLY, true))
        assertFalse(DashTrackPlan.requireMux(DashMergeMode.SEPARATE, true))
        assertFalse(DashTrackPlan.requireMux(DashMergeMode.MERGE_ONLY, false))
    }

    @Test fun motionPhotoWriteAppendsMp4AndXmp() {
        val dir = Files.createTempDirectory("motion-test").toFile()
        // 最小合法 JPEG：SOI + APP0(JFIF) + EOI 片段
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10,
            0x4A, 0x46, 0x49, 0x46, 0x00,
            0x01, 0x01, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
            0xFF.toByte(), 0xD9.toByte(),
        )
        val mp4 = ByteArray(2048) { 0x2A.toByte() }
        val still = File(dir, "still.jpg").also { it.writeBytes(jpeg) }
        val motion = File(dir, "motion.mp4").also { it.writeBytes(mp4) }
        val out = File(dir, "live.jpg")
        assertTrue(MotionPhotoWriter.write(still, motion, out))
        val bytes = out.readBytes()
        assertTrue(bytes.size == jpeg.size + mp4.size + 0 || bytes.size > mp4.size)
        // 末尾应保留动图原始字节
        assertTrue(bytes.takeLast(mp4.size).toByteArray().contentEquals(mp4))
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.contains("GCamera:MotionPhoto"))
        assertTrue(text.contains("oplus_8388608"))
        assertEquals(20L, MotionPhotoWriter.jfifEndOffset(jpeg).toLong())
    }

    @Test fun motionPhotoRejectsNonJpeg() {
        val dir = Files.createTempDirectory("motion-bad").toFile()
        val png = File(dir, "a.png").also { it.writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) }
        val motion = File(dir, "m.mp4").also { it.writeBytes(ByteArray(16)) }
        val out = File(dir, "out.jpg")
        assertFalse(MotionPhotoWriter.write(png, motion, out))
        assertFalse(out.exists())
    }
}
