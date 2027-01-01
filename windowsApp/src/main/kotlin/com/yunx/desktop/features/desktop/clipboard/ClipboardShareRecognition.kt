// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：剪贴板分享识别接缝。
// 完整解析（shareId/提取码/目录）归 AI-1 ShareLinkParser；剪贴板弹窗只需要「平台 + 链接」，
// 这里定义中性识别结果与注入口，并内置一份保守的 URL 识别兜底（域名规则与上游 ShareLinkParser 一致）。
// 合并时 MainAgent 把 recognizer 绑到 AI-1 ShareLinkParser 的适配器（一行映射）。
package com.yunx.desktop.features.desktop.clipboard

/** 剪贴板识别到的分享链接（中性模型，不依赖解析域类型） */
data class RecognizedShare(
    /** 平台标识（大写键：QUARK/UC/XUNLEI/BAIDU/C139/PAN123/PAN115/GUANGYA/ILANZOU/LANZOU/GITHUB） */
    val platformKey: String,
    /** 平台中文名（弹窗标题用） */
    val platformName: String,
    /** 识别到的分享链接原文 */
    val url: String
)

/** 分享链接识别器（AI-1 合并时绑定完整解析器） */
fun interface ShareLinkRecognizer {
    fun parse(text: String): RecognizedShare?
}

object ClipboardShareRecognition {

    @Volatile
    var recognizer: ShareLinkRecognizer = DefaultRecognizer

    /**
     * 兜底识别：只做「受支持平台的分享 URL」判定（域名规则对齐上游 ShareLinkParser），
     * 不做提取码/shareId 解析 —— 弹窗点「打开」后由 AI-1 解析页完整解析。
     */
    private object DefaultRecognizer : ShareLinkRecognizer {
        private val urlRegex = Regex("""https?://[^\s]+""")

        private val rules: List<Pair<Regex, Pair<String, String>>> = listOf(
            Regex("""pan\.quark\.cn/s/[A-Za-z0-9]+""", RegexOption.IGNORE_CASE) to ("QUARK" to "夸克"),
            Regex("""drive\.uc\.cn/s/[A-Za-z0-9]+""", RegexOption.IGNORE_CASE) to ("UC" to "UC"),
            Regex("""pan\.xunlei\.com/s/[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE) to ("XUNLEI" to "迅雷"),
            Regex("""pan\.baidu\.com/s/1[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE) to ("BAIDU" to "百度"),
            Regex("""yun\.139\.com/shareweb/""", RegexOption.IGNORE_CASE) to ("C139" to "139"),
            Regex("""123(?:865|pan)\.(?:com|cn)/s/[A-Za-z0-9]+-[A-Za-z0-9]+""", RegexOption.IGNORE_CASE) to ("PAN123" to "123"),
            Regex("""share\.123pan\.cn/123pan/[A-Za-z0-9-]+""", RegexOption.IGNORE_CASE) to ("PAN123" to "123"),
            Regex("""115(?:cdn|rc)?\.com/s/sw[A-Za-z0-9]+""", RegexOption.IGNORE_CASE) to ("PAN115" to "115"),
            Regex("""guangyapan\.com/s/[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE) to ("GUANGYA" to "光鸭"),
            Regex("""(?:^|[/.])ilanzou\.(?:com|net|org|cn)/s/[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE) to ("ILANZOU" to "蓝奏云优享版"),
            Regex("""(?:^|[/.])(?:lanzou[a-z0-9-]*|lan[zs]o[ux]|lanzn)\.(?:com|net|org|cn)/[A-Za-z0-9]+""", RegexOption.IGNORE_CASE) to ("LANZOU" to "蓝奏云"),
            Regex("""github\.com/[\w.-]+/[\w.-]+""", RegexOption.IGNORE_CASE) to ("GITHUB" to "GitHub")
        )

        override fun parse(text: String): RecognizedShare? {
            val url = urlRegex.find(text.trim())?.value ?: return null
            for ((regex, platform) in rules) {
                if (regex.containsMatchIn(url)) {
                    return RecognizedShare(platform.first, platform.second, url)
                }
            }
            return null
        }
    }
}
