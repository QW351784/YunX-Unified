/*
 * Copyright (C) 2026 CYQawa, tidain, YunX contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * 本文件把云析旧版 10 个网盘的个人盘接口（legacy/data/network 下的各平台 Api.kt，GPL-3.0 上游）逐项接入统一云盘契约
 * CloudProviderSpec，供 Windows 桌面端 / Android 端共用。协议实现全部复用旧 API，本层只做模型映射、
 * 凭据选取（AccountStore）与错误口径统一（CloudException）。
 */
package com.yunx.core.cloud

import com.yunx.core.account.AccountRecord
import com.yunx.core.account.AccountStore
import com.yunx.core.legacy.data.network.BaiduApi
import com.yunx.core.legacy.data.network.C139Api
import com.yunx.core.legacy.data.network.C139Constants
import com.yunx.core.legacy.data.network.GuangYaApi
import com.yunx.core.legacy.data.network.GuangYaDevice
import com.yunx.core.legacy.data.network.HttpClients
import com.yunx.core.legacy.data.network.ILanzouApi
import com.yunx.core.legacy.data.network.LanzouApi
import com.yunx.core.legacy.data.network.LanzouConstants
import com.yunx.core.legacy.data.network.LanzouLoginParams
import com.yunx.core.legacy.data.network.Pan115Api
import com.yunx.core.legacy.data.network.Pan115Constants
import com.yunx.core.legacy.data.network.Pan123Api
import com.yunx.core.legacy.data.network.Pan123Constants
import com.yunx.core.legacy.data.network.QuarkApi
import com.yunx.core.legacy.data.network.UCApi
import com.yunx.core.legacy.data.network.XunleiApi
import com.yunx.core.legacy.data.network.XunleiDeviceFingerprint
import com.yunx.core.legacy.data.network.model.DownloadLink as LegacyDownloadLink
import com.yunx.core.legacy.data.network.model.QuotaInfo as LegacyQuota
import com.yunx.core.legacy.data.network.model.ShareExpire
import com.yunx.core.legacy.data.network.model.ShareFile as LegacyFile
import com.yunx.core.legacy.data.network.model.ShareInfo as LegacyShareInfo
import com.yunx.core.legacy.data.upload.UploadIo as LegacyUploadIo
import com.yunx.core.legacy.data.upload.UploadSource as LegacyUploadSource
import com.yunx.core.parse.ShareResolutionService
import com.yunx.core.upload.UploadResult
import com.yunx.core.upload.UploadSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 个人网盘 Provider 的公共父类：统一账号解析、异常包装与直链请求头生成。 */
abstract class LegacyCloudProvider(
    platform: CloudPlatform,
    protected val accounts: AccountStore,
) : AbstractCloudProvider(platform) {

    private val shareService: ShareResolutionService by lazy { ShareResolutionService(accounts) }

    /** accountId 为空或 "default" 时回退到该平台的主账号。 */
    protected fun account(accountId: String): AccountRecord {
        val direct = accountId.takeIf { it.isNotBlank() && it != DEFAULT_ACCOUNT_ID }
            ?.let { accounts.get(it) }
            ?.takeIf { it.platform == platform.key }
        return direct ?: accounts.primary(platform.key)
            ?: throw CloudException("请先在「解析与账号」页登录${platform.label}")
    }

    protected fun requireCredential(value: String, label: String): String =
        value.takeIf { it.isNotBlank() } ?: throw CloudException("${platform.label}登录凭证缺少 $label，请重新登录")

    /** 统一把旧 API 的网络/解析异常转换为 CloudException，避免 UI 层出现未分类异常。 */
    protected fun <T> call(block: suspend () -> T): T = try {
        runBlocking { block() }
    } catch (e: CloudException) {
        throw e
    } catch (e: Exception) {
        throw CloudException(e.message?.takeIf { it.isNotBlank() } ?: "${platform.label}请求失败")
    }

    protected fun mapFile(f: LegacyFile): CloudFileEntry = CloudFileEntry(
        fid = f.fid,
        name = f.fname,
        size = f.fsize,
        isDir = f.isdir,
        thumbnailUrl = f.thumbnail?.url,
        fidToken = f.fidToken.takeIf { it.isNotBlank() } ?: f.fid,
        createdAt = f.modifyTime.toLongOrNull() ?: 0L,
        parentFid = f.pdirFid.takeIf { it.isNotBlank() },
    )

    protected fun mapQuota(q: LegacyQuota?): QuotaStatus? =
        q?.let { QuotaStatus(usedBytes = it.used, totalBytes = it.total) }

    protected fun linkRequest(
        credential: String,
        file: CloudFileEntry,
        link: LegacyDownloadLink,
    ): CloudLinkRequest {
        val normalized = link.copy(
            filename = link.filename.ifBlank { file.name },
            size = if (link.size > 0) link.size else file.size,
        )
        val parsePlatform = com.yunx.core.parse.CloudPlatform.fromKey(platform.key)
            ?: throw CloudException("不支持的平台：${platform.key}")
        val headers = shareService.downloadHeaders(parsePlatform, credential, normalized)
        return CloudLinkRequest(
            platform = platform,
            file = file,
            url = normalized.downloadUrl,
            headers = headers,
            previewUrl = normalized.downloadUrl.takeIf { normalized.isHls },
        )
    }

    /** 旧上传 API 前需要把统一 UploadSource 桥接成旧 UploadSource / UploadIo。 */
    protected fun runLegacyUpload(
        source: UploadSource,
        upload: suspend (LegacyUploadIo, LegacyUploadSource) -> String?,
    ): UploadResult {
        var temp: File? = null
        return try {
            val (legacySource, tempFile) = toLegacySource(source)
            temp = tempFile
            val io = LegacyUploadIo(
                file = legacySource,
                clientProvider = { HttpClients.apiClient() },
                onProgress = { _, _ -> },
            )
            val fileId = call { upload(io, legacySource) }
            if (fileId.isNullOrBlank()) UploadResult.failure("${platform.label}未返回上传后的文件标识")
            else UploadResult.success(fileId)
        } catch (e: CloudException) {
            UploadResult.failure(e.message ?: "上传失败")
        } catch (e: Exception) {
            UploadResult.failure(e.message?.takeIf { it.isNotBlank() } ?: "上传失败")
        } finally {
            temp?.delete()
        }
    }

    private fun toLegacySource(source: UploadSource): Pair<LegacyUploadSource, File?> {
        val localPath = source.localPath()
        if (localPath != null && File(localPath).isFile) {
            val legacy = LegacyUploadSource(
                path = localPath,
                name = source.name,
                size = source.size,
                mimeType = source.mimeType,
            )
            return legacy to null
        }
        val temp = File.createTempFile("yunx-upload-", ".part")
        FileOutputStream(temp).use { out ->
            var offset = 0L
            while (offset < source.size) {
                val length = minOf(1L shl 20, source.size - offset).toInt()
                if (length <= 0) break
                val chunk = source.readRange(offset, length)
                if (chunk.isEmpty()) break
                out.write(chunk)
                offset += chunk.size
            }
        }
        val legacy = LegacyUploadSource(
            path = temp.absolutePath,
            name = source.name,
            size = source.size,
            mimeType = source.mimeType,
        )
        return legacy to temp
    }

    companion object {
        const val DEFAULT_ACCOUNT_ID = "default"
    }
}

// ------------------------- 夸克 / UC -------------------------

class QuarkCloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.QUARK, accounts) {
    private val api by lazy { QuarkApi() }

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val acc = account(accountId)
        val cookie = requireCredential(acc.cookie, "Cookie")
        return call { api.listCloudFiles(dirId, cookie) }.orEmpty().map(::mapFile)
    }

    override fun quotaImpl(accountId: String): QuotaStatus? {
        val acc = account(accountId)
        return mapQuota(call { api.getQuota(requireCredential(acc.cookie, "Cookie")) })
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val link = call { api.getDownloadLink(file.fid, cookie) }
            ?: throw CloudException("夸克网盘未返回下载直链")
        return linkRequest(cookie, file, link)
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call { api.createFolder(name, parentId, cookie) }
            ?: throw CloudException("夸克网盘创建文件夹失败")
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        if (!call { api.renameFile(file.fid, newName, cookie) }) throw CloudException("夸克网盘重命名失败")
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        files.forEach { call { api.moveFile(it.fid, toDirId, cookie) } }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        files.forEach { call { api.deleteFile(it.fid, cookie) } }
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return runLegacyUpload(source) { io, file -> api.upload(io, file, parentId, cookie) }
    }

    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val token = call { api.getShareToken(share.shareId, share.passcode.orEmpty(), cookie) }
            ?: throw CloudException("夸克分享口令校验失败")
        val taskId = call {
            api.saveShareFile(
                shareId = share.shareId,
                stoken = token.stoken,
                pdirFid = "0",
                fid = file.fid,
                fidToken = file.fidToken.orEmpty(),
                toPdirFid = toDirId,
                cookie = cookie,
            )
        } ?: throw CloudException("夸克转存任务创建失败")
        call { api.pollTask(taskId, cookie) } ?: throw CloudException("夸克转存超时或失败")
    }

    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val urlType = if (plan.passcode.isNullOrBlank()) 1 else 2
        val shareId = call {
            api.createShare(
                fidList = request.files.map { it.fid },
                title = request.title,
                urlType = urlType,
                passcode = plan.passcode.orEmpty(),
                expiredType = plan.expireType,
                cookie = cookie,
            )
        } ?: throw CloudException("夸克网盘创建分享失败")
        val info = call { api.getShareInfo(shareId, cookie) }
            ?: throw CloudException("夸克网盘获取分享链接失败")
        return ShareInfo(
            url = info.shareUrl,
            passcode = info.passcode.ifBlank { plan.passcode },
            expireType = plan.expireType,
            title = request.title.ifBlank { info.title },
            fileCount = request.files.size,
        )
    }
}

class UcCloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.UC, accounts) {
    private val api by lazy { UCApi() }

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return call { api.listCloudFiles(dirId, cookie) }.orEmpty().map(::mapFile)
    }

    override fun quotaImpl(accountId: String): QuotaStatus? {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return mapQuota(call { api.getQuota(cookie) })
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val link = call { api.cloudGetDownloadLink(file.fid, cookie) }
            ?: throw CloudException("UC 网盘未返回下载直链")
        return linkRequest(cookie, file, link)
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call { api.createFolder(name, parentId, cookie) }
            ?: throw CloudException("UC 网盘创建文件夹失败")
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        if (!call { api.renameFile(file.fid, newName, cookie) }) throw CloudException("UC 网盘重命名失败")
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        files.forEach { call { api.moveFile(it.fid, toDirId, cookie) } }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        files.forEach { call { api.deleteFile(it.fid, cookie) } }
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return runLegacyUpload(source) { io, file -> api.upload(io, file, parentId, cookie) }
    }

    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val token = call { api.getShareToken(share.shareId, share.passcode.orEmpty(), cookie) }
            ?: throw CloudException("UC 分享口令校验失败")
        val taskId = call {
            api.saveShareFile(
                shareId = share.shareId,
                stoken = token.stoken,
                pdirFid = "0",
                fid = file.fid,
                fidToken = file.fidToken.orEmpty(),
                toPdirFid = toDirId,
                cookie = cookie,
            )
        } ?: throw CloudException("UC 转存任务创建失败")
        call { api.pollTask(taskId, cookie) } ?: throw CloudException("UC 转存超时或失败")
    }

    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val urlType = if (plan.passcode.isNullOrBlank()) 1 else 2
        val shareId = call {
            api.createShare(
                fidList = request.files.map { it.fid },
                title = request.title,
                urlType = urlType,
                passcode = plan.passcode.orEmpty(),
                expiredType = plan.expireType,
                cookie = cookie,
            )
        } ?: throw CloudException("UC 网盘创建分享失败")
        val info = call { api.getShareInfo(shareId, cookie) }
            ?: throw CloudException("UC 网盘获取分享链接失败")
        return ShareInfo(
            url = info.shareUrl,
            passcode = info.passcode.ifBlank { plan.passcode },
            expireType = plan.expireType,
            title = request.title.ifBlank { info.title },
            fileCount = request.files.size,
        )
    }
}

// ------------------------- 百度 -------------------------

class BaiduCloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.BAIDU, accounts) {
    private val api by lazy { BaiduApi() }

    private fun root(dirId: String): String = dirId.takeIf { it.isNotBlank() && it != "0" } ?: "/"

    private fun childPath(parentId: String, name: String): String {
        val parent = root(parentId).trimEnd('/')
        return if (parent.isEmpty()) "/$name" else "$parent/$name"
    }

    private fun pathOf(file: CloudFileEntry): String =
        file.fidToken?.takeIf { it.startsWith("/") } ?: "/${file.name}"

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return call { api.listCloudFiles(root(dirId), cookie) }.map(::mapFile)
    }

    override fun quotaImpl(accountId: String): QuotaStatus? {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return mapQuota(call { api.getQuota(cookie) })
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val dlink = call { api.fileMetasDlink(file.fid, cookie) }
        val legacy = LegacyDownloadLink(fid = file.fid, filename = file.name, downloadUrl = dlink, size = file.size)
        return linkRequest(cookie, file, legacy)
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        if (!call { api.createDir(childPath(parentId, name), cookie) }) {
            throw CloudException("百度网盘创建文件夹失败")
        }
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        if (!call { api.renameFile(pathOf(file), newName, cookie) }) throw CloudException("百度网盘重命名失败")
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        if (!call { api.moveFiles(files.map(::pathOf), root(toDirId), cookie) }) {
            throw CloudException("百度网盘移动失败")
        }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        if (!call { api.deleteFiles(files.map(::pathOf), cookie) }) throw CloudException("百度网盘删除失败")
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return runLegacyUpload(source) { io, file -> api.upload(io, file, root(parentId), cookie) }
    }

    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val passcode = share.passcode.orEmpty()
        val sekey = if (passcode.isBlank()) "" else call { api.verifyShare(share.shareId, passcode, cookie) }
        val listing = call { api.listShare(share.shareId, sekey, "", cookie, 1) }
        call { api.transfer(listing.shareId, listing.uk, sekey, file.fid, root(toDirId), cookie) }
    }

    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val period = ShareExpire.baiduPeriod(plan.expireType)
        val result = call {
            api.createShare(
                fsIds = request.files.map { it.fid },
                period = period,
                pwd = plan.passcode.orEmpty(),
                cookie = cookie,
            )
        }
        return ShareInfo(
            url = result.link,
            passcode = result.pwd.ifBlank { plan.passcode },
            expireType = plan.expireType,
            title = request.title,
            fileCount = request.files.size,
        )
    }
}

// ------------------------- 中国移动云盘 139 -------------------------

class C139CloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.C139, accounts) {
    private val api by lazy { C139Api() }

    private fun root(dirId: String): String = dirId.takeIf { it.isNotBlank() && it != "0" } ?: "/"

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return call { api.listCloudFiles(root(dirId), cookie) }.map(::mapFile)
    }

    override fun quotaImpl(accountId: String): QuotaStatus? {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return mapQuota(call { api.getQuota(cookie) })
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val link = call { api.getDownloadUrl(file.fid, cookie) }
            ?: throw CloudException("139 云盘未返回下载直链")
        return linkRequest(cookie, file, link.copy(filename = link.filename.ifBlank { file.name }))
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call { api.createDir(root(parentId), name, cookie) }
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        if (!call { api.renameFile(file.fid, newName, cookie) }) throw CloudException("139 云盘重命名失败")
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call { api.moveFiles(files.map { it.fid }, root(toDirId), cookie) }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call { api.deleteFiles(files.map { it.fid }, cookie) }
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return runLegacyUpload(source) { io, file -> api.upload(io, file, root(parentId), cookie) }
    }

    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        val acc = account(accountId)
        val cookie = requireCredential(acc.cookie, "Cookie")
        val account = C139Constants.extractAccountFull(cookie)
            ?: throw CloudException("139 云盘登录态缺少账号信息，请重新登录")
        val authorization = C139Constants.extractAuthorization(cookie)
        val taskId = call {
            api.createTransferTask(
                coIDLst = if (file.isDir) emptyList() else listOf(file.fid),
                catalogIDLst = if (file.isDir) listOf(file.fid) else emptyList(),
                toFolderId = root(toDirId),
                linkID = share.shareId,
                account = account,
                authorization = authorization,
            )
        } ?: throw CloudException("139 云盘转存任务创建失败")
        repeat(30) {
            val status = call { api.queryTransferTask(taskId, account, authorization) }
            if (status.done) return
            call { delay(800) }
        }
        throw CloudException("139 云盘转存超时")
    }

    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val info = call {
            api.createShare(
                coIDLst = request.files.filter { !it.isDir }.map { it.fid },
                caIDLst = request.files.filter { it.isDir }.map { it.fid },
                period = ShareExpire.daysOrNull(plan.expireType),
                dedicatedName = request.title.ifBlank { "分享文件" },
                cookie = cookie,
            )
        }
        return ShareInfo(
            url = info.shareUrl,
            passcode = info.passcode.ifBlank { plan.passcode },
            expireType = plan.expireType,
            title = info.title.ifBlank { request.title },
            fileCount = request.files.size,
        )
    }
}

// ------------------------- 123 云盘 -------------------------

class Pan123CloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.PAN123, accounts) {
    private val api by lazy { Pan123Api() }

    private fun toLegacy(file: CloudFileEntry) = LegacyFile(
        fid = file.fid,
        fname = file.name,
        fsize = file.size,
        isdir = file.isDir,
        pdirFid = file.parentFid.orEmpty(),
        fidToken = file.fidToken.orEmpty(),
    )

    private fun toLegacy(e: ShareFileEntry) = LegacyFile(
        fid = e.fid,
        fname = e.name,
        fsize = e.size,
        isdir = e.isDir,
        pdirFid = "",
        fidToken = e.fidToken.orEmpty(),
    )

    private fun expirationOf(expireType: Int): String {
        val days = ShareExpire.daysOrNull(expireType) ?: return Pan123Constants.EXPIRATION_FOREVER
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
        return format.format(Date(System.currentTimeMillis() + days * 86_400_000L))
    }

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        return call { api.listCloudFiles(dirId, token) }.map(::mapFile)
    }

    override fun quotaImpl(accountId: String): QuotaStatus? {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        return mapQuota(call { api.getQuota(token) })
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        val link = call { api.getDownloadLink(toLegacy(file), token) }
            ?: throw CloudException("123 云盘未返回下载直链")
        return linkRequest(token, file, link)
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        call { api.createDir(parentId, name, token) }
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        call { api.renameFile(file.fid, newName, token) }
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        call { api.moveFiles(files.map { it.fid }, toDirId, token) }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        call { api.deleteFiles(files.map(::toLegacy), token) }
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        return runLegacyUpload(source) { io, file -> api.upload(io, file, parentId, token) }
    }

    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        val pair = call {
            api.copySave(
                shareKey = share.shareId,
                sharePwd = share.passcode.orEmpty(),
                file = toLegacy(file),
                toDirFid = toDirId,
                token = token,
            )
        } ?: throw CloudException("123 云盘转存任务创建失败")
        call { api.pollCopySave(pair.first, pair.second, token) }
            ?: throw CloudException("123 云盘转存超时或失败")
    }

    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        val info = call {
            api.createShare(
                fileIds = request.files.map { it.fid },
                shareName = request.title.ifBlank { "分享文件" },
                expiration = expirationOf(plan.expireType),
                sharePwd = plan.passcode?.takeIf { it.isNotBlank() },
                token = token,
            )
        }
        return ShareInfo(
            url = info.shareUrl,
            passcode = info.passcode.ifBlank { plan.passcode },
            expireType = plan.expireType,
            title = info.title.ifBlank { request.title },
            fileCount = request.files.size,
        )
    }
}

// ------------------------- 115 网盘 -------------------------

class Pan115CloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.PAN115, accounts) {
    private val api by lazy { Pan115Api() }

    private fun toLegacy(file: CloudFileEntry) = LegacyFile(
        fid = file.fid,
        fname = file.name,
        fsize = file.size,
        isdir = file.isDir,
        pdirFid = file.parentFid.orEmpty(),
        fidToken = file.fidToken.orEmpty(),
    )

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val result = ArrayList<CloudFileEntry>()
        var offset = 0
        val limit = Pan115Constants.PAGE_LIMIT
        while (true) {
            val page = call { api.listFiles(dirId, cookie, offset, limit) }
            if (page.files.isEmpty()) break
            result += page.files.map(::mapFile)
            offset += page.files.size
            if (page.files.size < limit) break
            if (page.total > 0 && offset >= page.total) break
        }
        return result
    }

    override fun quotaImpl(accountId: String): QuotaStatus? {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return mapQuota(call { api.getQuota(cookie) })
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val link = call { api.getDownloadLink(toLegacy(file), cookie) }
            ?: throw CloudException("115 网盘未返回下载直链")
        return linkRequest(cookie, file, link)
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call { api.createDir(parentId, name, cookie) } ?: throw CloudException("115 网盘创建文件夹失败")
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call { api.rename(file.fid, newName, cookie) }
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call { api.move(files.map { it.fid }, toDirId, cookie) }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val parentId = files.firstOrNull()?.parentFid?.takeIf { it.isNotBlank() } ?: Pan115Constants.ROOT_CID
        call { api.delete(files.map { it.fid }, parentId, cookie) }
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return runLegacyUpload(source) { io, file -> api.upload(io, file, parentId, cookie) }
    }

    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call {
            api.receiveShare(
                shareCode = share.shareId,
                receiveCode = share.passcode.orEmpty(),
                fileId = file.fid,
                toCid = toDirId.ifBlank { Pan115Constants.ROOT_CID },
                cookie = cookie,
            )
        }
    }

    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val duration = ShareExpire.pan115Duration(plan.expireType)
        val info = call { api.createShare(request.files.map { it.fid }, duration, cookie) }
        return ShareInfo(
            url = info.shareUrl,
            passcode = info.passcode.ifBlank { plan.passcode },
            expireType = plan.expireType,
            title = info.title.ifBlank { request.title },
            fileCount = request.files.size,
        )
    }
}

// ------------------------- 光鸭云盘 -------------------------

class GuangYaCloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.GUANGYA, accounts) {
    private val api by lazy { GuangYaApi() }

    private fun toLegacy(file: CloudFileEntry) = LegacyFile(
        fid = file.fid,
        fname = file.name,
        fsize = file.size,
        isdir = file.isDir,
        pdirFid = file.parentFid.orEmpty(),
        fidToken = file.fidToken.orEmpty(),
    )

    private fun deviceOf(acc: AccountRecord) = GuangYaDevice(
        deviceId = acc.credentials["deviceId"].orEmpty(),
        deviceSign = acc.credentials["deviceSign"].orEmpty(),
    )

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        return call { api.listCloudFiles(token, dirId) }.map(::mapFile)
    }

    override fun quotaImpl(accountId: String): QuotaStatus? {
        val acc = account(accountId)
        val token = requireCredential(acc.accessToken, "AccessToken")
        return mapQuota(call { api.getQuota(token, deviceOf(acc)) })
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        val link = call { api.getDownloadLink(token, toLegacy(file)) }
            ?: throw CloudException("光鸭云盘未返回下载直链")
        return linkRequest(token, file, link)
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        call { api.createDir(token, parentId, name) }
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        call { api.renameFile(token, file.fid, newName) }
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        call { api.moveFiles(token, files.map { it.fid }, toDirId) }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        call { api.deleteFiles(token, files.map { it.fid }) }
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        return runLegacyUpload(source) { io, file -> api.upload(io, file, parentId, token) }
    }

    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        val shareToken = call { api.getShareAccessToken(share.shareId, share.passcode.orEmpty()) }
        call { api.restoreShare(token, shareToken, listOf(file.fid), toDirId) }
    }

    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo {
        val token = requireCredential(account(accountId).accessToken, "AccessToken")
        val info = call {
            api.createShare(
                accessToken = token,
                fileIds = request.files.map { it.fid },
                title = request.title.ifBlank { "分享文件" },
                expireDays = ShareExpire.daysOrNull(plan.expireType),
                passcode = plan.passcode?.takeIf { it.isNotBlank() },
            )
        }
        return ShareInfo(
            url = info.shareUrl,
            passcode = info.passcode.ifBlank { plan.passcode },
            expireType = plan.expireType,
            title = info.title.ifBlank { request.title },
            fileCount = request.files.size,
        )
    }
}

// ------------------------- 蓝奏云（旧版） -------------------------

class LanzouCloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.LANZOU, accounts) {
    private val api by lazy { LanzouApi() }

    @Volatile
    private var cachedParams: Pair<String, LanzouLoginParams>? = null

    private suspend fun loginParams(cookie: String): LanzouLoginParams {
        cachedParams?.takeIf { it.first == cookie }?.let { return it.second }
        val fetched = api.fetchLoginParams(cookie) ?: throw CloudException("蓝奏云登录态无效或已过期，请重新登录")
        cachedParams = cookie to fetched
        return fetched
    }

    private fun dirIdOf(raw: String): String = when {
        raw.isBlank() -> LanzouConstants.ROOT_FOLDER_ID
        raw.startsWith("d:") -> raw.removePrefix("d:")
        else -> raw
    }

    private fun fileIdOf(raw: String): String = raw.removePrefix("f:")

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return call {
            val p = loginParams(cookie)
            api.listCloudFiles(cookie, p.uid, p.vei, dirIdOf(dirId))
        }.map(::mapFile)
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val link = call {
            val p = loginParams(cookie)
            api.getPersonalDownloadLink(cookie, p.uid, p.vei, fileIdOf(file.fid), file.name)
        }
        return linkRequest(cookie, file, link)
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call {
            val p = loginParams(cookie)
            api.createFolder(cookie, p.uid, p.vei, dirIdOf(parentId), name)
        }
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        call {
            val p = loginParams(cookie)
            if (file.isDir) api.renameFolder(cookie, p.uid, p.vei, dirIdOf(file.fid), newName)
            else api.renameFile(cookie, p.uid, p.vei, fileIdOf(file.fid), newName)
        }
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        if (files.any { it.isDir }) throw CloudException("蓝奏云暂不支持移动文件夹")
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        files.forEach { file ->
            call {
                val p = loginParams(cookie)
                api.moveFile(cookie, p.uid, p.vei, dirIdOf(toDirId), fileIdOf(file.fid))
            }
        }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        files.forEach { file ->
            call {
                val p = loginParams(cookie)
                if (file.isDir) api.deleteFolder(cookie, p.uid, p.vei, dirIdOf(file.fid))
                else api.deleteFile(cookie, p.uid, p.vei, fileIdOf(file.fid))
            }
        }
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        return runLegacyUpload(source) { io, file ->
            val p = loginParams(cookie)
            api.upload(io, file, dirIdOf(parentId), cookie, p.uid, p.vei)
        }
    }

    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo {
        val cookie = requireCredential(account(accountId).cookie, "Cookie")
        val entry = request.files.singleOrNull()
            ?: throw CloudException("蓝奏云一次只能分享单个文件或文件夹")
        val info: LegacyShareInfo = call {
            val p = loginParams(cookie)
            if (entry.isDir) api.createFolderShare(cookie, p.uid, p.vei, dirIdOf(entry.fid))
            else api.createFileShare(cookie, p.uid, p.vei, fileIdOf(entry.fid))
        }
        return ShareInfo(
            url = info.shareUrl,
            passcode = info.passcode.ifBlank { plan.passcode },
            expireType = plan.expireType,
            title = info.title.ifBlank { request.title },
            fileCount = 1,
        )
    }
}

// ------------------------- 蓝奏云优享版 -------------------------

class ILanzouCloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.ILANZOU, accounts) {
    private val api by lazy { ILanzouApi() }

    private fun dirIdOf(raw: String): String = when {
        raw.isBlank() -> "0"
        raw.startsWith("d:") -> raw.removePrefix("d:")
        else -> raw
    }

    private fun fileIdOf(raw: String): String = raw.removePrefix("f:")

    private fun uuidOf(acc: AccountRecord): String =
        requireCredential(acc.credentials["uuid"].orEmpty(), "uuid")

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val acc = account(accountId)
        val token = requireCredential(acc.appToken, "AppToken")
        return call { api.listFiles(token, uuidOf(acc), dirIdOf(dirId)) }.map(::mapFile)
    }

    override fun quotaImpl(accountId: String): QuotaStatus? {
        val acc = account(accountId)
        val token = requireCredential(acc.appToken, "AppToken")
        return mapQuota(call { api.getQuota(token, uuidOf(acc)) })
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val acc = account(accountId)
        val token = requireCredential(acc.appToken, "AppToken")
        val userId = requireCredential(acc.credentials["userId"].orEmpty(), "userId")
        val link = call { api.getDownloadLink(token, uuidOf(acc), fileIdOf(file.fid), userId) }
            ?: throw CloudException("蓝奏云优享版未返回下载直链")
        return linkRequest(token, file, link.copy(filename = link.filename.ifBlank { file.name }))
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val acc = account(accountId)
        val token = requireCredential(acc.appToken, "AppToken")
        call { api.createDir(token, uuidOf(acc), dirIdOf(parentId), name) }
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val acc = account(accountId)
        val token = requireCredential(acc.appToken, "AppToken")
        call {
            if (file.isDir) api.renameFolder(token, uuidOf(acc), dirIdOf(file.fid), newName)
            else api.renameFile(token, uuidOf(acc), fileIdOf(file.fid), newName)
        }
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        val acc = account(accountId)
        val token = requireCredential(acc.appToken, "AppToken")
        val folderIds = files.filter { it.isDir }.map { dirIdOf(it.fid) }
        val fileIds = files.filter { !it.isDir }.map { fileIdOf(it.fid) }
        if (folderIds.isEmpty() && fileIds.isEmpty()) return
        call { api.moveEntries(token, uuidOf(acc), folderIds, fileIds, dirIdOf(toDirId)) }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val acc = account(accountId)
        val token = requireCredential(acc.appToken, "AppToken")
        val folderIds = files.filter { it.isDir }.map { dirIdOf(it.fid) }
        val fileIds = files.filter { !it.isDir }.map { fileIdOf(it.fid) }
        if (folderIds.isEmpty() && fileIds.isEmpty()) return
        call { api.deleteEntries(token, uuidOf(acc), folderIds, fileIds) }
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val acc = account(accountId)
        val token = requireCredential(acc.appToken, "AppToken")
        return runLegacyUpload(source) { io, file ->
            api.upload(io, file, dirIdOf(parentId), token, uuidOf(acc))
        }
    }

    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        val acc = account(accountId)
        val token = requireCredential(acc.appToken, "AppToken")
        val folderIds = if (file.isDir) listOf(dirIdOf(file.fid)) else emptyList()
        val fileIds = if (file.isDir) emptyList() else listOf(fileIdOf(file.fid))
        val transferKey = call {
            api.transferShare(token, uuidOf(acc), share.shareId, fileIds, folderIds, dirIdOf(toDirId))
        }
        if (transferKey.isBlank()) return
        repeat(30) {
            if (call { api.transferCount(token, uuidOf(acc), transferKey) } >= 1) return
            call { delay(500) }
        }
        throw CloudException("蓝奏云优享版转存超时")
    }
}

// ------------------------- 迅雷 -------------------------

class XunleiCloudProvider(accounts: AccountStore) : LegacyCloudProvider(CloudPlatform.XUNLEI, accounts) {
    private val api by lazy { XunleiApi() }

    private fun creds(acc: AccountRecord): Triple<String, String, String> {
        val token = requireCredential(acc.accessToken, "AccessToken")
        val deviceId = acc.deviceId.ifBlank { XunleiDeviceFingerprint.deviceId() }
        val captcha = acc.credentials["captchaToken"].orEmpty()
        return Triple(token, deviceId, captcha)
    }

    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        val (token, deviceId, captcha) = creds(account(accountId))
        return call { api.getFiles(dirId, token, deviceId, captcha) }.orEmpty().map(::mapFile)
    }

    override fun quotaImpl(accountId: String): QuotaStatus? {
        val (token, deviceId, captcha) = creds(account(accountId))
        return mapQuota(call { api.getQuota(token, deviceId, captcha) })
    }

    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest {
        val (token, deviceId, captcha) = creds(account(accountId))
        val link = call { api.getFileDetail(file.fid, token, deviceId, captcha) }
            ?: throw CloudException("迅雷云盘未返回下载直链")
        return linkRequest(token, file, link.copy(filename = link.filename.ifBlank { file.name }))
    }

    override fun createFolderImpl(accountId: String, parentId: String, name: String) {
        val (token, deviceId, captcha) = creds(account(accountId))
        call { api.createFolder(name, parentId, token, deviceId, captcha) }
            ?: throw CloudException("迅雷云盘创建文件夹失败")
    }

    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) {
        val (token, deviceId, captcha) = creds(account(accountId))
        if (!call { api.renameFile(file.fid, newName, token, deviceId, captcha) }) {
            throw CloudException("迅雷云盘重命名失败")
        }
    }

    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) {
        val (token, deviceId, captcha) = creds(account(accountId))
        call { api.moveFile(files.map { it.fid }, toDirId, token, deviceId, captcha) }
    }

    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) {
        val (token, deviceId, captcha) = creds(account(accountId))
        if (!call { api.deleteFiles(files.map { it.fid }, token, deviceId, captcha) }) {
            throw CloudException("迅雷云盘删除失败")
        }
    }

    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult {
        val (token, deviceId, captcha) = creds(account(accountId))
        return runLegacyUpload(source) { io, file -> api.upload(io, file, parentId, token, deviceId, captcha) }
    }

    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) {
        val (token, deviceId, captcha) = creds(account(accountId))
        val shareResult = call { api.getShare(share.shareId, share.passcode.orEmpty(), token, deviceId, captcha) }
            ?: throw CloudException("迅雷分享解析失败")
        call {
            api.restore(
                shareId = share.shareId,
                passCodeToken = shareResult.passCodeToken,
                parentFolderId = toDirId,
                fileIds = listOf(file.fid),
                accessToken = token,
                deviceId = deviceId,
                captchaToken = captcha,
            )
        }
    }

    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo {
        val (token, deviceId, captcha) = creds(account(accountId))
        val days = ShareExpire.xunleiDays(plan.expireType)
        val info = call {
            api.createShare(
                fileIds = request.files.map { it.fid },
                title = request.title,
                expirationDays = days,
                accessToken = token,
                deviceId = deviceId,
                captchaToken = captcha,
                passCode = plan.passcode.orEmpty(),
            )
        } ?: throw CloudException("迅雷云盘创建分享失败")
        return ShareInfo(
            url = info.shareUrl,
            passcode = info.passcode.ifBlank { plan.passcode },
            expireType = plan.expireType,
            title = info.title.ifBlank { request.title },
            fileCount = request.files.size,
        )
    }
}

/** 统一装配入口：Windows 桌面端与 Android 端都通过它构建已接入 10 平台个人网盘能力的注册表。 */
object CloudProviderFactory {
    fun create(accounts: AccountStore): List<CloudProviderSpec> = listOf(
        QuarkCloudProvider(accounts),
        UcCloudProvider(accounts),
        BaiduCloudProvider(accounts),
        C139CloudProvider(accounts),
        Pan123CloudProvider(accounts),
        Pan115CloudProvider(accounts),
        GuangYaCloudProvider(accounts),
        LanzouCloudProvider(accounts),
        ILanzouCloudProvider(accounts),
        XunleiCloudProvider(accounts),
    )

    fun registry(accounts: AccountStore): CloudProviderRegistry =
        CloudProviderRegistry(create(accounts))
}
