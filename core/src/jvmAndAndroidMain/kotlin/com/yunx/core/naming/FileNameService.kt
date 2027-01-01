/*
 * YunX (云析) - Unified shared core, stream 1 (file naming & media sniffing).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.naming

import com.yunx.core.legacy.data.download.DownloadPathPolicy
import com.yunx.core.legacy.data.download.MediaTypeSniffer
import com.yunx.core.legacy.util.DownloadFileNames

/** 文件名处理统一出口（AI-4 下载器/保存器与两端 UI 直接调用，不再各自复制规则）。 */
object FileNameService {

    /** 去掉路径非法字符并裁剪空白，保留正常中文/emoji。 */
    fun sanitize(name: String): String = DownloadPathPolicy.sanitizeName(name)

    /** 修复 `x.apk (1)` → `x (1).apk`、`x.md.txt` → `x.md`；其它形态原样返回。 */
    fun normalizeDownloadName(raw: String): String = DownloadFileNames.normalize(raw)

    /** 按头 16 字节判断真实图片类型（jpg/png/webp/gif/bmp），非图片返回 null。 */
    fun sniffImageExtension(head: ByteArray): String? = MediaTypeSniffer.sniffImageExtension(head)

    /** 仅当当前扩展名是图片类时，用文件头真实格式纠正扩展名；其它类型原样返回。 */
    fun correctImageExtension(head: ByteArray?, fileName: String): String =
        MediaTypeSniffer.correctImageName(head, fileName)
}
