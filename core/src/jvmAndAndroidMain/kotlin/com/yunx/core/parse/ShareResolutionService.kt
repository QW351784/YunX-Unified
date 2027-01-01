/*
 * YunX (云析) - Unified shared core, stream 1 (share resolution for 10 cloud drives).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.parse

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.AccountStore
import com.yunx.core.account.InMemoryAccountStore
import com.yunx.core.api.DirectDownloadLink
import com.yunx.core.legacy.data.db.ILanzouAccountEntity
import com.yunx.core.legacy.data.network.BaiduApi
import com.yunx.core.legacy.data.network.BaiduConstants
import com.yunx.core.legacy.data.network.BaiduP2pSpec
import com.yunx.core.legacy.data.network.C139Api
import com.yunx.core.legacy.data.network.C139Constants
import com.yunx.core.legacy.data.network.GuangYaApi
import com.yunx.core.legacy.data.network.GuangYaConstants
import com.yunx.core.legacy.data.network.ILanzouApi
import com.yunx.core.legacy.data.network.ILanzouConstants
import com.yunx.core.legacy.data.network.LanzouApi
import com.yunx.core.legacy.data.network.LanzouConstants
import com.yunx.core.legacy.data.network.Pan115Api
import com.yunx.core.legacy.data.network.Pan115Constants
import com.yunx.core.legacy.data.network.Pan123Api
import com.yunx.core.legacy.data.network.Pan123Constants
import com.yunx.core.legacy.data.network.QuarkApi
import com.yunx.core.legacy.data.network.QuarkConstants
import com.yunx.core.legacy.data.network.SharePlatform
import com.yunx.core.legacy.data.network.UCApi
import com.yunx.core.legacy.data.network.UCConstants
import com.yunx.core.legacy.data.network.XunleiApi
import com.yunx.core.legacy.data.network.XunleiConstants
import com.yunx.core.legacy.data.network.model.DownloadLink
import com.yunx.core.legacy.data.network.model.ShareFile
import com.yunx.core.legacy.data.network.model.ShareSession
import com.yunx.core.legacy.data.repository.BaiduResolveRepository
import com.yunx.core.legacy.data.repository.C139ResolveRepository
import com.yunx.core.legacy.data.repository.GuangYaResolveRepository
import com.yunx.core.legacy.data.repository.ILanzouAccountRepository
import com.yunx.core.legacy.data.repository.ILanzouResolveRepository
import com.yunx.core.legacy.data.repository.LanzouResolveRepository
import com.yunx.core.legacy.data.repository.Pan115ResolveRepository
import com.yunx.core.legacy.data.repository.Pan123ResolveRepository
import com.yunx.core.legacy.data.repository.QuarkResolveRepository
import com.yunx.core.legacy.data.repository.ShareResolveRepository
import com.yunx.core.legacy.data.repository.UCResolveRepository
import com.yunx.core.legacy.data.repository.XunleiResolveRepository
import com.yunx.core.api.DirectDownloadLink as PublicDirectLink

data class ShareSessionInfo(val platform: CloudPlatform, val shareId: String, val stoken: String, val title: String)

data class ShareThumbnailInfo(val url: String, val headers: Map<String, String> = emptyMap())

data class ShareEntry(
    val fid: String,
    val name: String,
    val size: Long,
    val isDir: Boolean,
    val parentFid: String,
    val fidToken: String,
    val modifiedTime: String = "",
    val thumbnail: ShareThumbnailInfo? = null,
) {
    internal fun toLegacy(): ShareFile = ShareFile(
        fid = fid,
        fname = name,
        fsize = size,
        isdir = isDir,
        pdirFid = parentFid,
        fidToken = fidToken,
        modifyTime = modifiedTime,
        thumbnail = thumbnail?.let {
            com.yunx.core.legacy.data.network.model.FileThumbnail(it.url, it.headers)
        },
    )

    companion object {
        internal fun fromLegacy(f: ShareFile): ShareEntry = ShareEntry(
            fid = f.fid,
            name = f.fname,
            size = f.fsize,
            isDir = f.isdir,
            parentFid = f.pdirFid,
            fidToken = f.fidToken,
            modifiedTime = f.modifyTime,
            thumbnail = f.thumbnail?.let { ShareThumbnailInfo(it.url, it.headers) },
        )
    }
}

/** 解析后的直链 + 临时转存目录清理标识 + HLS 标记。 */
data class ResolvedShareDownload(
    val download: PublicDirectLink,
    val cleanupDirFid: String? = null,
    val isHls: Boolean = false,
    val isGuest: Boolean = false,
)

/**
 * 10 网盘分享解析服务：createSession → listFiles → resolveDownload。
 *
 * - 账号凭证优先取调用参数 `credential`；传 null 时自动读取 [AccountStore] 主账号；
 *   显式传空串表示匿名/游客（仅夸克/UC 等免登录能力可用）。
 * - 下载请求头按 Android 原版 ResolveViewModel 规则一次性生成（Cookie/UA/Referer/Origin），
 *   保证交给下载层的 [DirectDownloadLink] 可直接请求 CDN，且敏感头只存在 headers 中。
 * - 本服务不访问 UI、不写历史；临时目录清理标识通过 [ResolvedShareDownload.cleanupDirFid] 返回。
 */
class ShareResolutionService(private val accountStore: AccountStore = InMemoryAccountStore()) {

    private val quarkApi by lazy { QuarkApi() }
    private val ucApi by lazy { UCApi() }
    private val xunleiApi by lazy { XunleiApi() }
    private val baiduApi by lazy { BaiduApi() }
    private val c139Api by lazy { C139Api() }
    private val pan123Api by lazy { Pan123Api() }
    private val pan115Api by lazy { Pan115Api() }
    private val guangYaApi by lazy { GuangYaApi() }
    private val ilanzouApi by lazy { ILanzouApi() }
    private val lanzouApi by lazy { LanzouApi() }

    private val quarkRepo by lazy { QuarkResolveRepository(quarkApi) }
    private val ucRepo by lazy { UCResolveRepository(ucApi) }
    private val xunleiRepo by lazy {
        XunleiResolveRepository(
            api = xunleiApi,
            accountProvider = { accountStore.primary("xunlei")?.accessToken?.takeIf { it.isNotBlank() } },
            deviceIdProvider = {
                accountStore.primary("xunlei")?.deviceId?.takeIf { it.isNotBlank() }
                    ?: com.yunx.core.legacy.data.network.XunleiDeviceFingerprint.deviceId()
            },
            captchaProvider = { accountStore.primary("xunlei")?.credentials?.get("captchaToken")?.takeIf { it.isNotBlank() } },
            accountByTokenProvider = { token ->
                accountStore.all("xunlei").firstOrNull { it.accessToken == token }?.let { acc ->
                    com.yunx.core.legacy.data.db.XunleiAccountEntity(
                        id = acc.id,
                        accessToken = acc.accessToken,
                        refreshToken = acc.refreshToken,
                        deviceId = acc.deviceId,
                        captchaToken = acc.credentials["captchaToken"].orEmpty(),
                        nickname = acc.nickname,
                        authType = acc.credentials["authType"].orEmpty(),
                        updatedAt = acc.updatedAt,
                        isPrimary = acc.isPrimary,
                        remark = acc.remark,
                    )
                }
            },
        )
    }
    private val baiduRepo by lazy { BaiduResolveRepository(baiduApi) }
    private val c139Repo by lazy { C139ResolveRepository(c139Api) }
    private val pan123Repo by lazy {
        Pan123ResolveRepository(pan123Api) { accountStore.primary("pan123")?.accessToken?.takeIf { it.isNotBlank() } }
    }
    private val pan115Repo by lazy { Pan115ResolveRepository(pan115Api) }
    private val guangYaRepo by lazy {
        GuangYaResolveRepository(guangYaApi) { accountStore.primary("guangya")?.accessToken?.takeIf { it.isNotBlank() } }
    }
    private val ilanzouAccountAdapter = object : ILanzouAccountRepository {
        override suspend fun getAccount(): ILanzouAccountEntity? =
            accountStore.primary("ilanzou")?.let { acc ->
                ILanzouAccountEntity(
                    id = acc.id,
                    appToken = acc.appToken,
                    uuid = acc.credentials["uuid"].orEmpty(),
                    account = acc.accountName,
                    password = acc.password,
                    userId = acc.credentials["userId"].orEmpty(),
                    nickname = acc.nickname,
                    updatedAt = acc.updatedAt,
                    isPrimary = acc.isPrimary,
                    remark = acc.remark,
                )
            }
    }
    private val ilanzouRepo by lazy { ILanzouResolveRepository(ilanzouApi, ilanzouAccountAdapter) }
    private val lanzouRepo by lazy { LanzouResolveRepository(lanzouApi) }

    suspend fun createSession(
        input: DetectedInput.CloudShare,
        pwd: String? = null,
        credential: String? = null,
    ): Result<ShareSessionInfo> {
        val cred = effectiveCredential(input.platform, credential)
        return repo(input.platform).createSession(input.url, pwd ?: input.pwd, cred).map {
            ShareSessionInfo(input.platform, it.shareId, it.stoken, it.title)
        }
    }

    suspend fun listFiles(
        platform: CloudPlatform,
        session: ShareSessionInfo,
        dirFid: String = defaultDirFid(platform),
        credential: String? = null,
    ): Result<List<ShareEntry>> {
        val cred = effectiveCredential(platform, credential)
        val legacy = ShareSession(session.shareId, session.stoken, session.title)
        return repo(platform).listFiles(legacy, dirFid, cred).map { list -> list.map(ShareEntry::fromLegacy) }
    }

    /**
     * 取单个分享文件直链。guest=true 时调用免登录链路（仅夸克/UC 支持，其它平台返回失败）。
     * 服务端临时转存目录由 `cleanupDirFid` 带回，下载完成后由调用方调用 [cleanupTempDir]。
     */
    suspend fun resolveDownload(
        platform: CloudPlatform,
        session: ShareSessionInfo,
        file: ShareEntry,
        credential: String? = null,
        guest: Boolean = false,
    ): Result<ResolvedShareDownload> {
        if (file.isDir) return Result.failure(IllegalArgumentException("文件夹不支持直接下载"))
        val cred = if (guest) "" else effectiveCredential(platform, credential)
        val legacySession = ShareSession(session.shareId, session.stoken, session.title)
        val legacyFile = file.toLegacy()
        val result = if (guest) {
            repo(platform).getGuestShareDownloadLink(legacySession, legacyFile)
        } else {
            repo(platform).getShareDownloadLink(legacySession, legacyFile, cred)
        }
        return result.map { link -> convert(platform, link, cred) }
    }

    suspend fun cleanupTempDir(platform: CloudPlatform, dirFid: String, credential: String? = null) {
        if (dirFid.isBlank()) return
        repo(platform).cleanupTempDir(dirFid, effectiveCredential(platform, credential))
    }

    private fun convert(platform: CloudPlatform, link: DownloadLink, credential: String): ResolvedShareDownload {
        val headers = downloadHeaders(platform, credential, link, link.guestCookie)
        val dto = PublicDirectLink(
            url = link.downloadUrl,
            headers = headers,
            fileName = link.filename,
            sizeBytes = link.size,
            mime = if (link.isHls) "application/vnd.apple.mpegurl" else null,
            platform = platform.key,
            sourceKind = "share",
            metadata = buildMap {
                if (!link.cleanupDirFid.isNullOrBlank()) put("cleanupDirFid", link.cleanupDirFid)
                if (link.isHls) put("hls", "true")
            },
        )
        return ResolvedShareDownload(dto, link.cleanupDirFid, link.isHls, link.guestCookie.isNotBlank())
    }

    private fun effectiveCredential(platform: CloudPlatform, explicit: String?): String {
        if (explicit != null) return explicit
        val account = accountStore.primary(platform.key) ?: return ""
        return credentialOf(platform, account)
    }

    private fun credentialOf(platform: CloudPlatform, account: AccountRecord): String = when (platform) {
        CloudPlatform.XUNLEI, CloudPlatform.PAN123, CloudPlatform.GUANGYA -> account.accessToken
        CloudPlatform.ILANZOU -> account.appToken
        else -> account.cookie
    }

    private fun repo(platform: CloudPlatform): ShareResolveRepository = when (platform) {
        CloudPlatform.QUARK -> quarkRepo
        CloudPlatform.UC -> ucRepo
        CloudPlatform.XUNLEI -> xunleiRepo
        CloudPlatform.BAIDU -> baiduRepo
        CloudPlatform.C139 -> c139Repo
        CloudPlatform.PAN123 -> pan123Repo
        CloudPlatform.PAN115 -> pan115Repo
        CloudPlatform.GUANGYA -> guangYaRepo
        CloudPlatform.ILANZOU -> ilanzouRepo
        CloudPlatform.LANZOU -> lanzouRepo
    }

    /** 与 Android 原版 currentDefaultDirFid 保持一致。 */
    fun defaultDirFid(platform: CloudPlatform): String = when (platform) {
        CloudPlatform.QUARK -> QuarkConstants.DEFAULT_PDIR_FID
        CloudPlatform.UC -> UCConstants.DEFAULT_PDIR_FID
        CloudPlatform.XUNLEI, CloudPlatform.C139, CloudPlatform.PAN123 -> "0"
        CloudPlatform.BAIDU, CloudPlatform.GUANGYA, CloudPlatform.ILANZOU, CloudPlatform.LANZOU -> ""
        CloudPlatform.PAN115 -> Pan115Constants.ROOT_CID
    }

    /**
     * 平台下载请求头（从 ResolveViewModel.buildDownloadHeaders 1:1 移植）。
     * 含 Cookie 等敏感头，只允许交给下载层，不得写日志/历史。
     */
    fun downloadHeaders(
        platform: CloudPlatform,
        credential: String,
        link: DownloadLink,
        guestCookie: String = link.guestCookie,
    ): Map<String, String> {
        val isGuestLink = guestCookie.isNotBlank()
        return when (platform) {
            CloudPlatform.XUNLEI -> mapOf("User-Agent" to XunleiConstants.APP_UA)
            CloudPlatform.BAIDU -> mapOf(
                "Cookie" to credential,
                "User-Agent" to if (BaiduP2pSpec.isP2p(link.downloadUrl)) BaiduConstants.UA_P2SP else BaiduConstants.UA_NETDISK,
            )
            CloudPlatform.C139 -> mapOf("User-Agent" to C139Constants.PC_UA)
            CloudPlatform.PAN115 -> mapOf(
                "Cookie" to Pan115Constants.mergeCookies(credential, guestCookie),
                "User-Agent" to Pan115Constants.CLIENT_UA,
                "Referer" to Pan115Constants.DOWNLOAD_REFERER,
            )
            CloudPlatform.PAN123 -> mapOf(
                "User-Agent" to Pan123Constants.WEB_UA,
                "Referer" to Pan123Constants.DOWNLOAD_REFERER,
            )
            CloudPlatform.GUANGYA -> mapOf(
                "User-Agent" to GuangYaConstants.WEB_UA,
                "Referer" to GuangYaConstants.DOWNLOAD_REFERER,
            )
            CloudPlatform.ILANZOU -> mapOf(
                "User-Agent" to ILanzouConstants.WEB_UA,
                "Referer" to ILanzouConstants.DOWNLOAD_REFERER,
                "Origin" to ILanzouConstants.WEB_SITE,
            )
            CloudPlatform.LANZOU -> {
                val origin = runCatching { java.net.URI(link.downloadUrl) }.getOrNull()
                    ?.let { "${it.scheme}://${it.host}" } ?: "https://pan.lanzoui.com"
                mapOf(
                    "User-Agent" to LanzouConstants.WEB_UA,
                    "Referer" to "$origin/",
                    "Cookie" to LanzouConstants.DOWN_IP_COOKIE,
                )
            }
            CloudPlatform.UC -> if (isGuestLink) mapOf(
                "Cookie" to guestCookie,
                "User-Agent" to UCConstants.GUEST_UA,
                "Sec-Ch-Ua" to UCConstants.GUEST_SEC_CH_UA,
                "Referer" to UCConstants.DOWNLOAD_REFERER,
                "Origin" to UCConstants.WEB_ORIGIN,
            ) else mapOf(
                "Cookie" to credential,
                "User-Agent" to UCConstants.USER_AGENT,
                "Referer" to UCConstants.DOWNLOAD_REFERER,
                "Origin" to UCConstants.WEB_ORIGIN,
            )
            CloudPlatform.QUARK -> if (isGuestLink) mapOf(
                "Cookie" to guestCookie,
                "User-Agent" to QuarkConstants.API_USER_AGENT,
                "Referer" to QuarkConstants.DOWNLOAD_REFERER,
            ) else mapOf(
                "Cookie" to credential,
                "User-Agent" to QuarkConstants.API_USER_AGENT,
                "Referer" to QuarkConstants.DOWNLOAD_REFERER,
            )
        }
    }
}
