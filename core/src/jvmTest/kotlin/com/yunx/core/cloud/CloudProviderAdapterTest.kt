// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 回归用例
// Provider 注册表 / 冻结契约 suspend 适配 / 能力守卫与不支持原因。
package com.yunx.core.cloud

import com.yunx.core.upload.UploadResult
import com.yunx.core.upload.UploadSource
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 假平台实现：覆盖全部动作，记录调用参数，不触网。 */
private class FakeProvider(
    platform: CloudPlatform,
    private val dirs: MutableMap<String, List<CloudFileEntry>> = mutableMapOf(),
) : AbstractCloudProvider(platform) {
    val calls = mutableListOf<String>()
    override fun listFilesImpl(accountId: String, dirId: String): List<CloudFileEntry> {
        calls += "list:$dirId"
        return dirs[dirId].orEmpty()
    }
    override fun downloadLinkImpl(accountId: String, file: CloudFileEntry): CloudLinkRequest =
        CloudLinkRequest(platform, file, "https://cdn/${file.fid}", headers = mapOf("Cookie" to "secret")).also { calls += "link:${file.fid}" }
    override fun quotaImpl(accountId: String): QuotaStatus = QuotaStatus(100, 1000)
    override fun createFolderImpl(accountId: String, parentId: String, name: String) { calls += "mkdir:$parentId:$name" }
    override fun renameImpl(accountId: String, file: CloudFileEntry, newName: String) { calls += "rename:$newName" }
    override fun moveImpl(accountId: String, files: List<CloudFileEntry>, toDirId: String) { calls += "move:$toDirId:${files.size}" }
    override fun deleteImpl(accountId: String, files: List<CloudFileEntry>) { calls += "delete:${files.size}" }
    override fun uploadImpl(accountId: String, parentId: String, source: UploadSource): UploadResult = UploadResult.success("new-1")
    override fun saveShareImpl(accountId: String, share: ShareRef, file: ShareFileEntry, toDirId: String) { calls += "save:$toDirId" }
    override fun createShareImpl(accountId: String, request: ShareCreateRequest, plan: ShareCreatePlan): ShareInfo =
        ShareInfo("https://pan.example/s/abc", plan.passcode, plan.expireType, request.title, request.files.size)
}

class CloudProviderAdapterTest {
    private val file = CloudFileEntry("f1", "a.mp4", size = 10, mime = "video/mp4")

    @Test fun `注册表十平台可注入且未接入给出明确提示`() {
        val registry = CloudProviderRegistry(listOf(FakeProvider(CloudPlatform.QUARK)))
        assertEquals(listOf(CloudPlatform.QUARK), registry.wiredPlatforms())
        assertEquals(9, registry.unwiredPlatforms().size)
        val error = assertFailsWith<CloudException> { registry.spec(CloudPlatform.BAIDU) }
        assertTrue(error.message!!.contains("尚未接入"))
        assertEquals("quark", registry.frozen(CloudPlatform.QUARK).platform)
        val mismatch = object : CloudProviderSpec by FakeProvider(CloudPlatform.QUARK) {
            override val platform = CloudPlatform.BAIDU
        }
        assertFailsWith<IllegalArgumentException> { registry.register(mismatch) }
    }

    @Test fun `冻结契约 suspend 方法全部委托到 spec`() = runBlocking {
        val provider = FakeProvider(CloudPlatform.QUARK)
        val adapter: com.yunx.core.api.CloudProvider = CloudProviderAdapter(provider)
        assertEquals("quark", adapter.platform)
        assertEquals("0", adapter.capabilities.rootFid)
        assertTrue(adapter.capabilities.supportsUpload)
        assertTrue(adapter.listCloudFiles("acc", "0").isEmpty())
        assertEquals("https://cdn/f1", adapter.getCloudDownloadLink("acc", CloudModelBridge.fromEntry(file)).url)
        assertEquals("cloud", adapter.getCloudDownloadLink("acc", CloudModelBridge.fromEntry(file)).sourceKind)
        adapter.createFolder("acc", "0", "新建")
        adapter.renameFile("acc", CloudModelBridge.fromEntry(file), "b.mp4")
        adapter.moveFiles("acc", listOf(CloudModelBridge.fromEntry(file)), "d9")
        adapter.deleteFiles("acc", listOf(CloudModelBridge.fromEntry(file)))
        val quota = adapter.getQuota("acc")!!
        assertEquals(100L, quota.usedBytes)
        val share = adapter.createShare("acc", listOf(CloudModelBridge.fromEntry(file)), "标题", true, "a1b2", 3)
        assertEquals("a1b2", share.passcode)
        assertEquals(3, share.expireType)
        val progress = mutableListOf<Pair<Long, Long>>()
        val result = adapter.uploadFile("acc", "0", com.yunx.core.api.UploadSource("mem:///x", "x", 1, "text/plain")) { a, b -> progress += a to b }
        assertTrue(result.success)
        assertEquals(listOf(0L to 1L, 1L to 1L), progress)
        adapter.saveShareFile("acc", com.yunx.core.api.ShareRef("quark", "sid"), com.yunx.core.api.ShareFile("s1", "s.mp4"), "0")
        assertTrue(provider.calls.contains("list:0") && provider.calls.contains("move:d9:1") && provider.calls.contains("save:0"))
    }

    @Test fun `能力守卫对不支持项抛带原因的 CloudException`() {
        val lanzou = FakeProvider(CloudPlatform.LANZOU)
        assertTrue(lanzou.listFiles("acc", "-1").isEmpty())
        val saveError = assertFailsWith<CloudException> { lanzou.saveShare("acc", ShareRef("lanzou", "s"), ShareFileEntry("1", "x"), "-1") }
        assertEquals(LANZOU_SHARE_SAVE_REASON, saveError.message)
        val ilanzou = FakeProvider(CloudPlatform.ILANZOU)
        assertTrue(assertFailsWith<CloudException> { ilanzou.createShare("acc", ShareCreateRequest(listOf(file))) }.message!!.contains("不支持创建分享"))
    }

    @Test fun `参数守卫：非法名称空选择与文件夹取链`() {
        val p = FakeProvider(CloudPlatform.QUARK)
        assertTrue(assertFailsWith<CloudException> { p.createFolder("acc", "0", "a/b") }.message!!.contains("不能包含"))
        assertTrue(assertFailsWith<CloudException> { p.delete("acc", emptyList()) }.message!!.contains("请先选择"))
        assertFailsWith<IllegalArgumentException> { p.downloadLink("acc", file.copy(isDir = true)) }
        assertTrue(assertFailsWith<CloudException> { p.rename("acc", file, "") }.message!!.contains("不能为空"))
    }

    @Test fun `百度目录归一与分享必填提取码在适配层生效`() = runBlocking {
        val baidu = FakeProvider(CloudPlatform.BAIDU, mutableMapOf("/" to listOf(file)))
        assertEquals(1, baidu.listFiles("acc", "0").size)
        assertTrue(baidu.calls.contains("list:/"))
        val adapter = CloudProviderAdapter(baidu)
        assertTrue(assertFailsWith<CloudException> { adapter.createShare("acc", listOf(CloudModelBridge.fromEntry(file)), "t", false, "", 1) }.message!!.contains("提取码"))
        assertEquals(com.yunx.core.api.SharePasscodeMode.required, adapter.capabilities.sharePasscodeMode)
    }
}
