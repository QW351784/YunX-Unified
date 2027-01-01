/*
 * YunX (云析) - Unified shared core, stream 1 tests.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.naming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NamingServiceTest {

    @Test fun normalizesRedundantTxtAndConflictSuffix() {
        assertEquals("report.md", FileNameService.normalizeDownloadName("report.md.txt"))
        assertEquals("report.MD", FileNameService.normalizeDownloadName("report.MD.txt"))
        assertEquals("backup (1).apk", FileNameService.normalizeDownloadName("backup.apk (1)"))
        assertEquals("notes (2).zip", FileNameService.normalizeDownloadName("notes.zip (2)"))
        assertEquals("普通文件.txt", FileNameService.normalizeDownloadName("普通文件.txt"))
        assertEquals("x (1).apk", FileNameService.normalizeDownloadName("x.apk (1)"))
        assertEquals("raw", FileNameService.normalizeDownloadName("raw"))
    }

    @Test fun sniffsImageHeadersAndCorrectsExtensions() {
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val gif = "GIF89a".toByteArray()
        val webp = "RIFF0000WEBP".toByteArray()
        val bmp = "BM".toByteArray()
        assertEquals("jpg", FileNameService.sniffImageExtension(jpg))
        assertEquals("png", FileNameService.sniffImageExtension(png))
        assertEquals("gif", FileNameService.sniffImageExtension(gif))
        assertEquals("webp", FileNameService.sniffImageExtension(webp))
        assertEquals("bmp", FileNameService.sniffImageExtension(bmp))
        assertNull(FileNameService.sniffImageExtension("plain text".toByteArray()))

        assertEquals("cover.png", FileNameService.correctImageExtension(png, "cover.jpg"))
        assertEquals("cover.png", FileNameService.correctImageExtension(png, "cover.jpeg"))
        assertEquals("cover.jpg", FileNameService.correctImageExtension(jpg, "cover.png"))
        assertEquals("a.png", FileNameService.correctImageExtension(png, "a.webp"))
        assertEquals("a.zip", FileNameService.correctImageExtension(png, "a.zip"))
        assertEquals("a.png", FileNameService.correctImageExtension(png, "a.jpg"))
        assertEquals("a.jpg", FileNameService.correctImageExtension(null, "a.jpg"))
        assertEquals("a.jpg", FileNameService.correctImageExtension(byteArrayOf(), "a.jpg"))
    }

    @Test fun sanitizesIllegalPathCharactersAndLongNames() {
        assertEquals("a_b_c_d_e_f_g_h_", FileNameService.sanitize("a/b\\c:d*e?f\"g<h>"))
        assertEquals("标题_测试.mp4", FileNameService.sanitize("标题:测试.mp4"))
        val longName = "长".repeat(130) + ".mp4"
        val s = FileNameService.sanitize(longName)
        assertEquals(104, s.length)
        assertEquals("mp4", s.substringAfterLast('.'))
    }
}
