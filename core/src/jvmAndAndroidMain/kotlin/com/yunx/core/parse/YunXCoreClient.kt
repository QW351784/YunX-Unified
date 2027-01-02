/*
 * YunX (云析) - Unified shared core, stream 1 (unified parse client).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.parse

import com.yunx.core.account.AccountStore
import com.yunx.core.account.InMemoryAccountStore
import com.yunx.core.api.DirectDownloadLink
import com.yunx.core.auth.AuthBackupService
import com.yunx.core.history.BookmarkRepository
import com.yunx.core.history.HistoryEntry
import com.yunx.core.history.HistoryRepository
import com.yunx.core.history.InMemoryBookmarkStore
import com.yunx.core.history.InMemoryHistoryStore

/** 统一解析结果：UI 只需要处理这几种分支。 */
sealed interface InputResolution {
    data class CloudShare(
        val platform: CloudPlatform,
        val session: ShareSessionInfo,
        val entries: List<ShareEntry>,
        val viaKouling: ResolvedKouling? = null,
    ) : InputResolution

    data class Video(val output: VideoParseOutput) : InputResolution

    data class Direct(val input: DetectedInput.DirectUrl, val link: DirectDownloadLink) : InputResolution

    data class Failure(val message: String, val cause: Throwable? = null) : InputResolution

    data class Unsupported(val message: String) : InputResolution
}

/**
 * 流 1 对 UI（Android / Windows）的唯一门面：把输入识别、网盘分享、视频解析、口令、历史记录串起来。
 *
 * 不依赖任何 Android / Compose 类型，两端可以直接共用。历史由本类在解析成功后自动记录；
 * 快捷保存/收藏由 UI 调用 [bookmarkRepository] 完成。
 */
class YunXCoreClient(
    val accountStore: AccountStore = InMemoryAccountStore(),
    val historyStore: com.yunx.core.history.HistoryStore = InMemoryHistoryStore(),
    val bookmarkStore: com.yunx.core.history.BookmarkStore = InMemoryBookmarkStore(),
) {
    val shareService = ShareResolutionService(accountStore)
    val videoService = VideoParseService(accountStore)
    val koulingService = KoulingService(accountStore)
    val historyRepository = HistoryRepository(historyStore)
    val bookmarkRepository = BookmarkRepository(bookmarkStore)

    /**
     * 识别并解析用户输入：
     * - 网盘分享/口令：建会话并列出根目录（口令自动追到真实分享链接）；
     * - 视频链接：平台解析并返回媒体列表；
     * - 直链：包装成 [DirectDownloadLink]（不访问网络、不写历史）；
     * - 失败：返回可展示的中文原因。
     */
    suspend fun resolve(rawText: String, credential: String? = null): InputResolution {
        val input = LinkInputDetector.detect(rawText)
        return resolveDetected(input, credential, depth = 0)
    }

    private suspend fun resolveDetected(input: DetectedInput, credential: String?, depth: Int): InputResolution {
        return when (input) {
            is DetectedInput.DirectUrl -> InputResolution.Direct(input, LinkInputDetector.directUrlToLink(input))
            is DetectedInput.Unrecognized -> InputResolution.Unsupported("未识别到可解析的链接或口令，请检查后重试")
            is DetectedInput.Video -> {
                videoService.parse(input).fold(
                    onSuccess = { out ->
                        recordVideoHistory(input, out)
                        InputResolution.Video(out)
                    },
                    onFailure = { e -> InputResolution.Failure(friendlyError(e), e) },
                )
            }
            is DetectedInput.CloudShare -> openShare(input.platform, input.url, input.pwd, credential)
                .let { result ->
                    when (result) {
                        is InputResolution.Failure -> result
                        is InputResolution.CloudShare -> {
                            recordShareHistory(result.platform, input.url, input.pwd.orEmpty(), result.session)
                            result
                        }
                        else -> result
                    }
                }
            is DetectedInput.C139Kouling, is DetectedInput.XunleiKouling, is DetectedInput.StarSeaCommand -> {
                if (depth >= 2) return InputResolution.Failure("口令解析嵌套过深，请直接粘贴分享链接")
                val resolved = koulingService.resolve(input)
                if (resolved == null) return InputResolution.Unsupported("不支持的口令类型")
                resolved.fold(
                    onSuccess = { k ->
                        val next = LinkInputDetector.detect(k.shareUrl)
                        if (next is DetectedInput.CloudShare) {
                            when (val inner = openShare(next.platform, k.shareUrl, next.pwd ?: k.password.ifBlank { null }, credential)) {
                                is InputResolution.CloudShare -> {
                                    val withKouling = inner.copy(viaKouling = k)
                                    recordShareHistory(next.platform, k.shareUrl, next.pwd ?: k.password, withKouling.session)
                                    withKouling
                                }
                                else -> inner
                            }
                        } else {
                            InputResolution.Failure("口令返回的链接无法识别：${k.shareUrl}")
                        }
                    },
                    onFailure = { e -> InputResolution.Failure(friendlyError(e), e) },
                )
            }
        }
    }

    /** 从已识别的网盘分享建会话并列出根目录（不记录历史，调用方决定）。 */
    private suspend fun openShare(
        platform: CloudPlatform,
        url: String,
        pwd: String?,
        credential: String?,
    ): InputResolution {
        val input = DetectedInput.CloudShare(
            platform = platform,
            shareId = "",
            pwd = pwd,
            url = url,
            rawText = url,
        )
        val session = shareService.createSession(input, pwd = pwd, credential = credential).getOrElse { e ->
            return InputResolution.Failure(friendlyError(e), e)
        }
        val entries = shareService.listFiles(platform, session, credential = credential).getOrElse { e ->
            return InputResolution.Failure(friendlyError(e), e)
        }
        return InputResolution.CloudShare(platform, session, entries)
    }

    /**
     * 解析单个文件的直链；credential 传 null 用主账号，显式空串匿名/游客。
     * 返回结果里的 headers 只应交给下载层（流 4），不要打印或存入历史。
     */
    suspend fun resolveDownload(
        platform: CloudPlatform,
        session: ShareSessionInfo,
        file: ShareEntry,
        credential: String? = null,
        guest: Boolean = false,
    ): Result<ResolvedShareDownload> = shareService.resolveDownload(platform, session, file, credential, guest)

    private suspend fun recordShareHistory(platform: CloudPlatform, url: String, pwd: String, session: ShareSessionInfo) {
        runCatching {
            historyRepository.record(
                HistoryEntry(
                    id = "",
                    sourceType = HistoryEntry.SOURCE_DRIVE,
                    platform = platform.key,
                    link = url,
                    pwd = pwd,
                    title = session.title,
                    detail = "shareId=${session.shareId}",
                    lastResolvedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    private suspend fun recordVideoHistory(input: DetectedInput.Video, out: VideoParseOutput) {
        runCatching {
            historyRepository.record(
                HistoryEntry(
                    id = "",
                    sourceType = HistoryEntry.SOURCE_VIDEO,
                    platform = input.site.key,
                    link = out.url.ifBlank { input.url },
                    title = out.title,
                    author = out.author,
                    cover = out.cover,
                    detail = out.text.take(300),
                    lastResolvedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    private fun friendlyError(e: Throwable): String {
        val raw = e.message?.trim().orEmpty()
        // 旧版异常 message 已是中文可展示文案；网络异常/超时补一层提示
        if (raw.isNotEmpty() && raw.any { it.code in 0x4E00..0x9FFF }) return raw
        return when (e) {
            is java.net.UnknownHostException -> "网络不可用：无法连接解析服务，请检查网络后重试"
            is java.net.SocketTimeoutException -> "解析超时，请稍后重试"
            is javax.net.ssl.SSLException -> "安全连接失败，请检查网络或代理设置"
            else -> "解析失败：${raw.ifBlank { e.javaClass.simpleName }}"
        }
    }

    companion object {
        fun authBackup() = AuthBackupService
    }
}
